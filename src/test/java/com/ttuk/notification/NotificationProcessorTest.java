package com.ttuk.notification;

import com.ttuk.category.CategoryReader;
import com.ttuk.category.MemberCategoryRepository;
import com.ttuk.category.dto.CategorySubscriber;
import com.ttuk.category.dto.CategorySummaries;
import com.ttuk.category.dto.CategorySummary;
import com.ttuk.participation.ParticipationRepository;
import com.ttuk.grouppurchase.GroupPurchase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.data.domain.Limit;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;

import static com.ttuk.notification.NotificationProcessor.CHUNK_SIZE;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import com.ttuk.grouppurchase.GroupPurchaseRepository;

// 구독자 이어 읽기 반복만 확인한다. afterId를 갱신하지 않는 버그는 끝없이 돌기 때문에 시간 제한으로 실패시킨다.
@Timeout(5)
class NotificationProcessorTest {

    private static final long FRESH_FOOD_ID = 1L;

    private final GroupPurchaseRepository groupPurchaseRepository = mock(GroupPurchaseRepository.class);
    private final MemberCategoryRepository memberCategoryRepository = mock(MemberCategoryRepository.class);
    private final CategoryReader categoryReader = mock(CategoryReader.class);
    private final NotificationWriter notificationWriter = mock(NotificationWriter.class);
    private final NotificationProcessor processor = new NotificationProcessor(
            groupPurchaseRepository, Clock.systemDefaultZone(),
            memberCategoryRepository, categoryReader, notificationWriter, JsonMapper.builder().build(),
            mock(ParticipationRepository.class));



    @BeforeEach
    void setUp() {
        given(categoryReader.findAll())
                .willReturn(new CategorySummaries(List.of(new CategorySummary(FRESH_FOOD_ID, "신선식품"))));
        // 이 테스트는 이어 읽기 반복만 본다. 공동구매는 항상 열려 있는 것으로 둔다.
        GroupPurchase open = mock(GroupPurchase.class);
        given(open.isJoinableAt(any(LocalDateTime.class))).willReturn(true);
        given(groupPurchaseRepository.findById(7L)).willReturn(Optional.of(open));
    }

    @Test
    @DisplayName("한 묶음이 꽉 차면 마지막 구독 번호 다음부터 이어 읽고, 덜 찬 묶음을 저장한 뒤 멈춘다")
    void process_continuesFromLastSubscription() {
        List<CategorySubscriber> fullChunk = subscribers(1, CHUNK_SIZE);
        List<CategorySubscriber> lastChunk = subscribers(CHUNK_SIZE + 1, CHUNK_SIZE + 3);
        given(memberCategoryRepository.findSubscribersAfter(eq(FRESH_FOOD_ID), eq(0L), any(Limit.class)))
                .willReturn(fullChunk);
        given(memberCategoryRepository.findSubscribersAfter(eq(FRESH_FOOD_ID), eq((long) CHUNK_SIZE), any(Limit.class)))
                .willReturn(lastChunk);

        processor.process(message());

        then(memberCategoryRepository).should(times(2)).findSubscribersAfter(anyLong(), anyLong(), any(Limit.class));
        then(notificationWriter).should().saveAll(any(NotificationContent.class), eq(memberIdsOf(fullChunk)));
        then(notificationWriter).should().saveAll(any(NotificationContent.class), eq(memberIdsOf(lastChunk)));
    }

    @Test
    @DisplayName("구독자가 한 묶음과 정확히 같으면 한 번 더 읽어 비어 있는 것을 보고 멈춘다")
    void process_exactChunk_stopsOnEmpty() {
        List<CategorySubscriber> fullChunk = subscribers(1, CHUNK_SIZE);
        given(memberCategoryRepository.findSubscribersAfter(eq(FRESH_FOOD_ID), eq(0L), any(Limit.class)))
                .willReturn(fullChunk);
        given(memberCategoryRepository.findSubscribersAfter(eq(FRESH_FOOD_ID), eq((long) CHUNK_SIZE), any(Limit.class)))
                .willReturn(List.of());

        processor.process(message());

        then(memberCategoryRepository).should(times(2)).findSubscribersAfter(anyLong(), anyLong(), any(Limit.class));
        then(notificationWriter).should(times(1)).saveAll(any(NotificationContent.class), any());
    }

    private NotificationOutboxMessage message() {
        return new NotificationOutboxMessage(
                15L, 7L, NotificationType.NEW_GROUP_PURCHASE, "{\"categoryId\":1,\"title\":\"대파 한 단\"}");
    }

    // 구독 번호 from~to, 회원 번호는 구독 번호 + 100.
    private List<CategorySubscriber> subscribers(int from, int to) {
        return IntStream.rangeClosed(from, to)
                .mapToObj(number -> new CategorySubscriber((long) number, number + 100L))
                .toList();
    }

    private List<Long> memberIdsOf(List<CategorySubscriber> subscribers) {
        return subscribers.stream().map(CategorySubscriber::memberId).toList();
    }
}