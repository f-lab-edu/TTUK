package com.ttuk.notification;

import com.ttuk.category.Category;
import com.ttuk.category.CategoryRepository;
import com.ttuk.category.MemberCategory;
import com.ttuk.category.MemberCategoryRepository;
import com.ttuk.category.dto.CategorySubscriber;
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
import org.springframework.data.domain.Limit;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Import(TestcontainersConfig.class)
class NotificationStorageIntegrationTest {

    private static final long FRESH_FOOD_ID = 1L;
    private static final long PROCESSED_FOOD_ID = 2L;
    private static final String MESSAGE = "구독한 신선식품 카테고리에 '대파 한 단' 공동구매가 열렸어요";

    @Autowired
    NotificationWriter notificationWriter;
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
    Clock clock;

    private GroupPurchase groupPurchase;
    private NotificationOutbox outbox;

    @BeforeEach
    void setUp() {
        Member seller = memberRepository.save(Member.builder()
                .email("seller@ttuk.kr")
                .encodedPassword("{noop}a123456789")
                .nickname("진도농장")
                .role(MemberRole.SELLER)
                .phoneNum("01011112222")
                .zipCode("06236")
                .address("서울시 강남구 테헤란로 123")
                .build());
        Category category = categoryRepository.findById(FRESH_FOOD_ID).orElseThrow();
        groupPurchase = groupPurchaseRepository.save(GroupPurchase.builder()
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
    }

    // 알림 → 아웃박스 → 구독 → 공동구매 → 회원 순서로, 가리키는 쪽부터 지운다.
    @AfterEach
    void cleanUp() {
        notificationRepository.deleteAllInBatch();
        outboxRepository.deleteAllInBatch();
        memberCategoryRepository.deleteAllInBatch();
        groupPurchaseRepository.deleteAll();
        memberRepository.deleteAllInBatch();
    }

    @Test
    @DisplayName("받는 회원마다 같은 내용의 알림을 한 줄씩 안 읽음 상태로 저장한다")
    void saveAll_savesRowPerMember() {
        Member first = saveBuyer(1);
        Member second = saveBuyer(2);
        Member third = saveBuyer(3);

        notificationWriter.saveAll(content(), List.of(first.getId(), second.getId(), third.getId()));

        List<Notification> saved = notificationRepository.findAll();
        assertThat(saved)
                .extracting(notification -> notification.getMember().getId())
                .containsExactlyInAnyOrder(first.getId(), second.getId(), third.getId());
        assertThat(saved).allSatisfy(notification -> {
            assertThat(notification.getOutbox().getId()).isEqualTo(outbox.getId());
            assertThat(notification.getGroupPurchase().getId()).isEqualTo(groupPurchase.getId());
            assertThat(notification.getType()).isEqualTo(NotificationType.NEW_GROUP_PURCHASE);
            assertThat(notification.getMessage()).isEqualTo(MESSAGE);
            assertThat(notification.isRead()).isFalse();
            assertThat(notification.getCreatedAt()).isNotNull();
            assertThat(notification.getReadAt()).isNull();
        });
    }

    @Test
    @DisplayName("같은 아웃박스의 알림을 다시 저장해도 회원마다 한 줄만 남는다")
    void saveAll_twice_keepsOnePerMember() {
        List<Long> memberIds = List.of(saveBuyer(1).getId(), saveBuyer(2).getId(), saveBuyer(3).getId());

        notificationWriter.saveAll(content(), memberIds);
        notificationWriter.saveAll(content(), memberIds);

        assertThat(notificationRepository.count()).isEqualTo(3);
    }

    @Test
    @DisplayName("구독자는 해당 카테고리만, 넘긴 구독 번호 다음부터, 정한 개수만큼 구독 순서대로 읽는다")
    void findSubscribersAfter() {
        Member first = subscribe(saveBuyer(1), FRESH_FOOD_ID);
        Member second = subscribe(saveBuyer(2), FRESH_FOOD_ID);
        subscribe(saveBuyer(3), PROCESSED_FOOD_ID);
        Member third = subscribe(saveBuyer(4), FRESH_FOOD_ID);

        List<CategorySubscriber> firstChunk =
                memberCategoryRepository.findSubscribersAfter(FRESH_FOOD_ID, 0L, Limit.of(2));
        List<CategorySubscriber> secondChunk = memberCategoryRepository.findSubscribersAfter(
                FRESH_FOOD_ID, firstChunk.getLast().subscriptionId(), Limit.of(2));

        assertThat(firstChunk).extracting(CategorySubscriber::memberId)
                .containsExactly(first.getId(), second.getId());
        assertThat(secondChunk).extracting(CategorySubscriber::memberId)
                .containsExactly(third.getId());
    }

    private NotificationContent content() {
        return new NotificationContent(
                outbox.getId(), groupPurchase.getId(), NotificationType.NEW_GROUP_PURCHASE, MESSAGE);
    }

    private Member saveBuyer(int number) {
        return memberRepository.save(Member.builder()
                .email("buyer" + number + "@ttuk.kr")
                .encodedPassword("{noop}a123456789")
                .nickname("구매자" + number)
                .role(MemberRole.BUYER)
                .phoneNum("010" + "%08d".formatted(number))
                .zipCode("06236")
                .address("서울시 강남구 테헤란로 123")
                .build());
    }

    private Member subscribe(Member member, long categoryId) {
        Category category = categoryRepository.findById(categoryId).orElseThrow();
        memberCategoryRepository.save(new MemberCategory(member, category));
        return member;
    }
}