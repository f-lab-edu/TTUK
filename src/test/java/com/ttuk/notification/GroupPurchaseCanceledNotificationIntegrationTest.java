package com.ttuk.notification;

import com.ttuk.category.CategoryRepository;
import com.ttuk.grouppurchase.DiscountType;
import com.ttuk.grouppurchase.GroupPurchase;
import com.ttuk.grouppurchase.GroupPurchaseRepository;
import com.ttuk.member.Member;
import com.ttuk.member.MemberRepository;
import com.ttuk.member.MemberRole;
import com.ttuk.participation.Participation;
import com.ttuk.participation.ParticipationRepository;
import com.ttuk.support.TestcontainersConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Import(TestcontainersConfig.class)
class GroupPurchaseCanceledNotificationIntegrationTest {

    private static final long FRESH_FOOD_ID = 1L;
    // 제목·사유를 검증 최대 길이로 둬서 가장 긴 문구(276자)도 잘리지 않고 저장되는지 함께 본다.
    private static final String TITLE = "대".repeat(50);
    private static final String REASON = "사".repeat(200);

    @Autowired
    NotificationProcessor processor;
    @Autowired
    NotificationRepository notificationRepository;
    @Autowired
    NotificationOutboxRepository outboxRepository;
    @Autowired
    ParticipationRepository participationRepository;
    @Autowired
    GroupPurchaseRepository groupPurchaseRepository;
    @Autowired
    CategoryRepository categoryRepository;
    @Autowired
    MemberRepository memberRepository;
    @Autowired
    JdbcClient jdbcClient;
    @Autowired
    JsonMapper jsonMapper;
    @Autowired
    Clock clock;

    private GroupPurchase groupPurchase;
    private LocalDateTime now;

    @BeforeEach
    void setUp() {
        now = LocalDateTime.now(clock).withNano(0);
        Member seller = saveMember(0, MemberRole.SELLER);
        groupPurchase = groupPurchaseRepository.save(GroupPurchase.builder()
                .seller(seller)
                .category(categoryRepository.getReferenceById(FRESH_FOOD_ID))
                .title(TITLE)
                .unit("단")
                .basePrice(3000)
                .floorPrice(2500)
                .discountType(DiscountType.RATE)
                .discountValue(5)
                .discountStepSize(10)
                .maxHeadcount(50)
                .closeAt(now.plusDays(3))
                .build());
    }

    // 알림 → 아웃박스 → 참여 → 공동구매 → 회원 순서로, 가리키는 쪽부터 지운다.
    @AfterEach
    void cleanUp() {
        notificationRepository.deleteAllInBatch();
        outboxRepository.deleteAllInBatch();
        participationRepository.deleteAllInBatch();
        groupPurchaseRepository.deleteAll();
        memberRepository.deleteAllInBatch();
    }

    @Test
    @DisplayName("판매자 취소 메시지는 그 공동구매의 JOINED 참여자에게만, 제목과 사유가 잘리지 않은 문구로 저장된다")
    void process_notifiesJoinedParticipants() {
        Member first = saveMember(1, MemberRole.BUYER);
        Member second = saveMember(2, MemberRole.BUYER);
        Member left = saveMember(3, MemberRole.BUYER);
        join(first);
        join(second);
        cancel(join(left));
        NotificationOutbox outbox = saveOutbox(jsonMapper.writeValueAsString(new GroupPurchaseCanceledPayload(TITLE, REASON)));

        processor.process(NotificationOutboxMessage.from(outbox));

        String expected = "[" + TITLE + "] 판매자가 공동구매를 취소했습니다. 사유: " + REASON;
        List<Notification> saved = notificationRepository.findAll();
        assertThat(saved)
                .extracting(notification -> notification.getMember().getId())
                .containsExactlyInAnyOrder(first.getId(), second.getId());
        assertThat(saved).allSatisfy(notification -> {
            assertThat(notification.getType()).isEqualTo(NotificationType.GROUP_PURCHASE_CANCELED);
            assertThat(notification.getMessage()).isEqualTo(expected).hasSize(276);
        });
    }

    @Test
    @DisplayName("payload를 읽을 수 없거나 사유·공동구매 번호가 없으면 다시 해도 안 되는 메시지로 본다")
    void process_invalidMessage() {
        NotificationOutbox outbox = saveOutbox("{}");

        assertThatThrownBy(() -> processor.process(message(outbox.getId(), groupPurchase.getId(), "not-json")))
                .isInstanceOf(InvalidNotificationMessageException.class);
        assertThatThrownBy(() -> processor.process(message(outbox.getId(), groupPurchase.getId(), "{\"title\":\"대파 한 단\"}")))
                .isInstanceOf(InvalidNotificationMessageException.class);
        assertThatThrownBy(() -> processor.process(message(outbox.getId(), null, "{\"title\":\"대파 한 단\",\"reason\":\"물량 부족\"}")))
                .isInstanceOf(InvalidNotificationMessageException.class);
        assertThat(notificationRepository.count()).isZero();
    }

    private NotificationOutbox saveOutbox(String payload) {
        return outboxRepository.save(NotificationOutbox.builder()
                .groupPurchase(groupPurchase)
                .type(NotificationType.GROUP_PURCHASE_CANCELED)
                .payload(payload)
                .build());
    }

    private NotificationOutboxMessage message(Long outboxId, Long groupPurchaseId, String payload) {
        return new NotificationOutboxMessage(outboxId, groupPurchaseId, NotificationType.GROUP_PURCHASE_CANCELED, payload);
    }

    private Participation join(Member buyer) {
        return participationRepository.save(Participation.builder()
                .groupPurchase(groupPurchase)
                .member(buyer)
                .quantity(1)
                .joinedAt(now)
                .build());
    }

    // 구매자 취소처럼 CANCELED로 바꾼다. joined_member_id는 DB가 계산해 NULL이 된다.
    private void cancel(Participation participation) {
        jdbcClient.sql("update participation set status = 'CANCELED', canceled_by = 'BUYER', canceled_at = ? where id = ?")
                .params(now, participation.getId())
                .update();
    }

    private Member saveMember(int number, MemberRole role) {
        return memberRepository.save(Member.builder()
                .email("member" + number + "@ttuk.kr")
                .encodedPassword("{noop}a123456789")
                .nickname("회원" + number)
                .role(role)
                .phoneNum("0101111000" + number)
                .zipCode("06236")
                .address("서울시 강남구 테헤란로 123")
                .build());
    }

}