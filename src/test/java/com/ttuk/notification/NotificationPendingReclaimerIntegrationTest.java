package com.ttuk.notification;

import com.ttuk.category.Category;
import com.ttuk.category.CategoryRepository;
import com.ttuk.category.MemberCategory;
import com.ttuk.category.MemberCategoryRepository;
import com.ttuk.grouppurchase.DiscountType;
import com.ttuk.grouppurchase.GroupPurchase;
import com.ttuk.grouppurchase.GroupPurchaseRepository;
import com.ttuk.member.Member;
import com.ttuk.member.MemberRepository;
import com.ttuk.member.MemberRole;
import com.ttuk.support.TestcontainersConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Range;
import org.springframework.data.redis.connection.RedisStreamCommands.XClaimOptions;
import org.springframework.data.redis.connection.stream.Consumer;
import org.springframework.data.redis.connection.stream.PendingMessages;
import org.springframework.data.redis.connection.stream.ReadOffset;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.connection.stream.StreamOffset;
import org.springframework.data.redis.connection.stream.StreamReadOptions;
import org.springframework.data.redis.core.StreamOperations;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

// 워커가 꺼진 기본 테스트 설정에서 다시 처리기를 직접 만들어 부른다(컨테이너와 경쟁하지 않게).
// "다른 서버가 가져가 놓고 끝내지 못한 메시지"는 가짜 컨슈머로 꺼낸 뒤, XCLAIM의 IDLE·RETRYCOUNT로 멈춘 시간과 전달 횟수를 정해 만든다.
@SpringBootTest
@Import(TestcontainersConfig.class)
class NotificationPendingReclaimerIntegrationTest {

    private static final long FRESH_FOOD_ID = 1L;
    private static final String DEAD_CONSUMER = "dead-worker";

    @Autowired
    NotificationStreamRepository streamRepository;
    @Autowired
    NotificationStreamGroup streamGroup;
    @Autowired
    NotificationStreamListener listener;
    @Autowired
    NotificationRepository notificationRepository;
    @Autowired
    NotificationOutboxRepository outboxRepository;
    @Autowired
    MemberCategoryRepository memberCategoryRepository;
    @Autowired
    GroupPurchaseRepository groupPurchaseRepository;
    @Autowired
    CategoryRepository categoryRepository;
    @Autowired
    MemberRepository memberRepository;
    @Autowired
    StringRedisTemplate redisTemplate;
    @Autowired
    Clock clock;

    private NotificationPendingReclaimer reclaimer;
    private StreamOperations<String, String, String> stream;
    private NotificationOutbox outbox;

    @BeforeEach
    void setUp() {
        reclaimer = new NotificationPendingReclaimer(redisTemplate, listener);
        stream = redisTemplate.opsForStream();
        redisTemplate.delete(NotificationStreamRepository.STREAM_KEY);
        streamGroup.createIfAbsent();

        Member seller = saveMember("seller@ttuk.kr", "진도농장", MemberRole.SELLER, "01011112222");
        Category category = categoryRepository.findById(FRESH_FOOD_ID).orElseThrow();
        GroupPurchase groupPurchase = groupPurchaseRepository.save(GroupPurchase.builder()
                .seller(seller)
                .category(category)
                .title("대파 한 단")
                .description("진도 대파, 11/12 수확")
                .unit("단")
                .basePrice(3000)
                .floorPrice(2500)
                .discountType(DiscountType.RATE)
                .discountValue(5)
                .discountStepSize(10)
                .maxHeadcount(50)
                .closeAt(LocalDateTime.now(clock).plusDays(3).withNano(0))
                .build());
        outbox = outboxRepository.save(NotificationOutbox.builder()
                .groupPurchase(groupPurchase)
                .type(NotificationType.NEW_GROUP_PURCHASE)
                .payload("{\"categoryId\":1,\"title\":\"대파 한 단\"}")
                .build());

        Member buyer = saveMember("buyer@ttuk.kr", "구매자", MemberRole.BUYER, "01033334444");
        memberCategoryRepository.save(new MemberCategory(buyer, category));
    }

    @AfterEach
    void cleanUp() {
        redisTemplate.delete(NotificationStreamRepository.STREAM_KEY);
        notificationRepository.deleteAllInBatch();
        outboxRepository.deleteAllInBatch();
        memberCategoryRepository.deleteAllInBatch();
        groupPurchaseRepository.deleteAll();
        memberRepository.deleteAllInBatch();
    }

    @Test
    @DisplayName("전달 횟수만큼 기다린 메시지는 이 서버가 가져와 알림을 저장하고 ACK한다")
    void reclaim_reprocessesIdleMessage() {
        RecordId recordId = deliverToDeadConsumer();
        makeIdle(recordId, 1, NotificationPendingReclaimer.retryWait(1));

        reclaimer.reclaim();

        assertThat(notificationRepository.count()).isEqualTo(1);
        assertThat(pending().size()).isZero();
    }

    @Test
    @DisplayName("전달 횟수가 한도에 닿은 메시지는 알림을 만들지 않고 ACK해서 포기한다")
    void reclaim_givesUpAtMaxDeliveryCount() {
        RecordId recordId = deliverToDeadConsumer();
        makeIdle(recordId, NotificationPendingReclaimer.MAX_DELIVERY_COUNT,
                NotificationPendingReclaimer.retryWait(NotificationPendingReclaimer.MAX_DELIVERY_COUNT));
        reclaimer.reclaim();

        assertThat(notificationRepository.count()).isZero();
        assertThat(pending().size()).isZero();
    }

    @Test
    @DisplayName("가져간 지 5분이 안 된 메시지는 처리 중일 수 있어 건드리지 않는다")
    void reclaim_leavesRecentlyDeliveredMessage() {
        deliverToDeadConsumer();

        reclaimer.reclaim();

        assertThat(notificationRepository.count()).isZero();
        PendingMessages pending = pending();
        assertThat(pending.size()).isEqualTo(1);
        assertThat(pending.get(0).getConsumerName()).isEqualTo(DEAD_CONSUMER);
    }

    @Test
    @DisplayName("전달 횟수가 늘면 더 오래 기다린다: 2번 전달된 메시지는 6분 멈춰도 아직 가져오지 않는다")
    void reclaim_waitsLongerAfterMoreDeliveries() {
        RecordId recordId = deliverToDeadConsumer();
        makeIdle(recordId, 2, Duration.ofMinutes(6));

        reclaimer.reclaim();

        assertThat(notificationRepository.count()).isZero();
        PendingMessages pending = pending();
        assertThat(pending.size()).isEqualTo(1);
        assertThat(pending.get(0).getConsumerName()).isEqualTo(DEAD_CONSUMER);
        assertThat(pending.get(0).getTotalDeliveryCount()).isEqualTo(2);
    }

    // 다른 서버가 메시지를 꺼내 가고(XREADGROUP) ACK하지 않은 상태를 만든다.
    private RecordId deliverToDeadConsumer() {
        RecordId recordId = streamRepository.add(NotificationOutboxMessage.from(outbox));
        stream.read(Consumer.from(NotificationStreamGroup.GROUP, DEAD_CONSUMER),
                StreamReadOptions.empty().count(1),
                StreamOffset.create(NotificationStreamRepository.STREAM_KEY, ReadOffset.lastConsumed()));
        return recordId;
    }

    // 같은 주인으로 XCLAIM하면서 멈춘 시간(IDLE)과 전달 횟수(RETRYCOUNT)를 원하는 값으로 적어 둔다.
    private void makeIdle(RecordId recordId, long deliveryCount, Duration idle) {
        stream.claim(NotificationStreamRepository.STREAM_KEY, NotificationStreamGroup.GROUP, DEAD_CONSUMER,
                XClaimOptions.minIdle(Duration.ZERO)
                        .ids(recordId)
                        .idle(idle)
                        .retryCount(deliveryCount));
    }

    private PendingMessages pending() {
        return stream.pending(NotificationStreamRepository.STREAM_KEY, NotificationStreamGroup.GROUP,
                Range.unbounded(), 10);
    }

    private Member saveMember(String email, String nickname, MemberRole role, String phoneNum) {
        return memberRepository.save(Member.builder()
                .email(email)
                .encodedPassword("{noop}a123456789")
                .nickname(nickname)
                .role(role)
                .phoneNum(phoneNum)
                .zipCode("06236")
                .address("서울시 강남구 테헤란로 123")
                .build());
    }

}