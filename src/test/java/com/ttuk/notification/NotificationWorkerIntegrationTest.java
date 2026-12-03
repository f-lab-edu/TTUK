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
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.connection.stream.StreamInfo.XInfoGroup;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.annotation.DirtiesContext;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

// 워커를 켠 채로 Stream에 메시지를 넣고, 워커가 알아서 꺼내 처리하는지 본다.
// 끝나면 컨텍스트를 닫는다. 남겨 두면 뒤에 도는 다른 테스트 중에도 워커가 Stream을 읽어 알림 행을 만든다.
@SpringBootTest(properties = "ttuk.notification.worker.enabled=true")
@Import(TestcontainersConfig.class)
@DirtiesContext
class NotificationWorkerIntegrationTest {

    private static final long FRESH_FOOD_ID = 1L;
    private static final Duration WAIT = Duration.ofSeconds(5);

    @Autowired
    NotificationStreamRepository streamRepository;
    @Autowired
    NotificationStreamGroup streamGroup;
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

    private NotificationOutbox outbox;

    @BeforeEach
    void setUp() {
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
    @DisplayName("Stream에 메시지가 들어오면 워커가 꺼내 구독자 알림을 저장하고 ACK한다")
    void worker_savesNotificationAndAcknowledges() {
        streamRepository.add(NotificationOutboxMessage.from(outbox));

        await().atMost(WAIT).untilAsserted(() -> {
            assertThat(notificationRepository.count()).isEqualTo(1);
            assertThat(group().pendingCount()).isZero();
        });
    }

    @Test
    @DisplayName("처리할 수 없는 메시지는 알림을 만들지 않고 ACK해서 처리 중 목록에 남기지 않는다")
    void worker_acknowledgesInvalidMessage() {
        RecordId recordId = redisTemplate.opsForStream().add(StreamRecords
                .string(Map.of("type", "NEW_GROUP_PURCHASE"))
                .withStreamKey(NotificationStreamRepository.STREAM_KEY));

        await().atMost(WAIT).untilAsserted(() -> {
            XInfoGroup group = group();
            assertThat(group.lastDeliveredId()).isEqualTo(recordId.getValue());
            assertThat(group.pendingCount()).isZero();
        });
        assertThat(notificationRepository.count()).isZero();
    }

    @Test
    @DisplayName("Stream 키가 지워져 컨슈머 그룹이 사라져도 다시 만들어 이어서 처리한다")
    void worker_recreatesGroupAfterStreamDeleted() {
        redisTemplate.delete(NotificationStreamRepository.STREAM_KEY);

        streamRepository.add(NotificationOutboxMessage.from(outbox));

        await().atMost(WAIT).untilAsserted(() ->
                assertThat(notificationRepository.count()).isEqualTo(1));
    }

    private XInfoGroup group() {
        return redisTemplate.opsForStream().groups(NotificationStreamRepository.STREAM_KEY).stream()
                .filter(group -> group.groupName().equals(NotificationStreamGroup.GROUP))
                .findFirst()
                .orElseThrow();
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