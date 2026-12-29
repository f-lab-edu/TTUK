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
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Import(TestcontainersConfig.class)
class NotificationProcessorIntegrationTest {

    private static final long FRESH_FOOD_ID = 1L;
    private static final long PROCESSED_FOOD_ID = 2L;
    private static final String PAYLOAD = "{\"categoryId\":1,\"title\":\"대파 한 단\"}";

    @Autowired
    NotificationProcessor processor;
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
    JdbcTemplate jdbcTemplate;
    @Autowired
    Clock clock;

    private GroupPurchase groupPurchase;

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
    @DisplayName("새 공동구매 메시지는 그 카테고리 구독자에게만 카테고리 이름이 들어간 알림으로 저장된다")
    void process_notifiesSubscribersOfCategory() {
        Member first = subscribe(saveBuyer(1), FRESH_FOOD_ID);
        Member second = subscribe(saveBuyer(2), FRESH_FOOD_ID);
        Member third = subscribe(saveBuyer(3), FRESH_FOOD_ID);
        subscribe(saveBuyer(4), PROCESSED_FOOD_ID);
        NotificationOutbox outbox = saveOutbox();

        processor.process(NotificationOutboxMessage.from(outbox));

        String categoryName = categoryRepository.findById(FRESH_FOOD_ID).orElseThrow().getName();
        List<Notification> saved = notificationRepository.findAll();
        assertThat(saved)
                .extracting(notification -> notification.getMember().getId())
                .containsExactlyInAnyOrder(first.getId(), second.getId(), third.getId());
        assertThat(saved).allSatisfy(notification -> {
            assertThat(notification.getOutbox().getId()).isEqualTo(outbox.getId());
            assertThat(notification.getMessage())
                    .isEqualTo("구독한 " + categoryName + " 카테고리에 '대파 한 단' 공동구매가 열렸어요");
        });
    }

    @Test
    @DisplayName("payload가 깨졌거나 필요한 값이 없으면 다시 처리할 수 없는 메시지로 알린다")
    void process_invalidPayload() {
        subscribe(saveBuyer(1), FRESH_FOOD_ID);
        NotificationOutbox outbox = saveOutbox();

        assertThatThrownBy(() -> processor.process(messageWithPayload(outbox, "not-json")))
                .isInstanceOf(InvalidNotificationMessageException.class);
        assertThatThrownBy(() -> processor.process(messageWithPayload(outbox, "{\"title\":\"대파 한 단\"}")))
                .isInstanceOf(InvalidNotificationMessageException.class);
        assertThat(notificationRepository.count()).isZero();
        assertThatThrownBy(() -> processor.process(new NotificationOutboxMessage(
                outbox.getId(), null, NotificationType.NEW_GROUP_PURCHASE, PAYLOAD)))
                .isInstanceOf(InvalidNotificationMessageException.class);
    }

    @Test
    @DisplayName("처리 전에 판매자가 취소한 공동구매는 알림을 저장하지 않고 정상 처리로 끝낸다")
    void process_canceledGroupPurchase_skips() {
        subscribe(saveBuyer(1), FRESH_FOOD_ID);
        NotificationOutbox outbox = saveOutbox();
        jdbcTemplate.update("""
                update group_purchase
                   set status = 'CANCELED', final_headcount = 0, final_price = 3000,
                       cancel_reason = '재고 부족', canceled_at = ?
                 where id = ?
                """, LocalDateTime.now(clock), groupPurchase.getId());

        processor.process(NotificationOutboxMessage.from(outbox));

        assertThat(notificationRepository.count()).isZero();
    }

    @Test
    @DisplayName("처리 전에 마감 시각이 지난 공동구매는 알림을 저장하지 않고 정상 처리로 끝낸다")
    void process_closedGroupPurchase_skips() {
        subscribe(saveBuyer(1), FRESH_FOOD_ID);
        NotificationOutbox outbox = saveOutbox();
        jdbcTemplate.update("update group_purchase set close_at = ? where id = ?",
                LocalDateTime.now(clock).minusMinutes(1), groupPurchase.getId());

        processor.process(NotificationOutboxMessage.from(outbox));

        assertThat(notificationRepository.count()).isZero();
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

    private NotificationOutbox saveOutbox() {
        return outboxRepository.save(NotificationOutbox.builder()
                .groupPurchase(groupPurchase)
                .type(NotificationType.NEW_GROUP_PURCHASE)
                .payload(PAYLOAD)
                .build());
    }

    // 깨진 payload는 아웃박스의 json 컬럼에 저장할 수 없어서 메시지를 직접 만든다.
    private NotificationOutboxMessage messageWithPayload(NotificationOutbox outbox, String payload) {
        return new NotificationOutboxMessage(
                outbox.getId(), groupPurchase.getId(), NotificationType.NEW_GROUP_PURCHASE, payload);
    }
}