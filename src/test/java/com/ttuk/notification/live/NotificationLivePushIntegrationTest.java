package com.ttuk.notification.live;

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
import com.ttuk.notification.Notification;
import com.ttuk.notification.NotificationOutbox;
import com.ttuk.notification.NotificationOutboxMessage;
import com.ttuk.notification.NotificationOutboxRepository;
import com.ttuk.notification.NotificationRepository;
import com.ttuk.notification.NotificationStreamGroup;
import com.ttuk.notification.NotificationStreamListener;
import com.ttuk.notification.NotificationStreamRepository;
import com.ttuk.notification.NotificationType;
import com.ttuk.support.TestcontainersConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.connection.stream.Consumer;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.ReadOffset;
import org.springframework.data.redis.connection.stream.StreamOffset;
import org.springframework.data.redis.connection.stream.StreamReadOptions;
import org.springframework.data.redis.core.StreamOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyEmitter.DataWithMediaType;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter.SseEventBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;

// 리스너 → Redis Pub/Sub → 구독자 → DB 조회 → 연결로 전송까지 실제 Redis·DB로 확인한다.
// 실제 HTTP 연결 대신 목 연결을 연결 목록에 직접 등록한다(HTTP SSE 연결은 NotificationLiveStreamIntegrationTest에서 확인).
@SpringBootTest
@Import(TestcontainersConfig.class)
class NotificationLivePushIntegrationTest {

    private static final long FRESH_FOOD_ID = 1L;

    @Autowired
    NotificationStreamListener listener;
    @Autowired
    NotificationStreamRepository streamRepository;
    @Autowired
    NotificationStreamGroup streamGroup;
    @Autowired
    NotificationLiveEmitters emitters;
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
    JsonMapper jsonMapper;
    @Autowired
    Clock clock;

    private final SseEmitter subscriberTab = mock(SseEmitter.class);
    private final SseEmitter otherTab = mock(SseEmitter.class);
    private Member subscriber;
    private Member other;
    private GroupPurchase groupPurchase;
    private NotificationOutbox outbox;

    @BeforeEach
    void setUp() {
        redisTemplate.delete(NotificationStreamRepository.STREAM_KEY);
        streamGroup.createIfAbsent();

        Member seller = saveMember("seller@ttuk.kr", "진도농장", MemberRole.SELLER, "01011112222");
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

        subscriber = saveMember("buyer@ttuk.kr", "구매자", MemberRole.BUYER, "01033334444");
        memberCategoryRepository.save(new MemberCategory(subscriber, category));
        other = saveMember("other@ttuk.kr", "다른구매자", MemberRole.BUYER, "01055556666");
    }

    @AfterEach
    void cleanUp() {
        emitters.remove(subscriber.getId(), subscriberTab);
        emitters.remove(other.getId(), otherTab);
        redisTemplate.delete(NotificationStreamRepository.STREAM_KEY);
        notificationRepository.deleteAllInBatch();
        outboxRepository.deleteAllInBatch();
        memberCategoryRepository.deleteAllInBatch();
        groupPurchaseRepository.deleteAll();
        memberRepository.deleteAllInBatch();
    }

    @Test
    @DisplayName("알림을 저장하면 연결된 구독자에게 notification 이벤트가 알림 번호와 함께 가고, 구독 안 한 회원에게는 가지 않는다")
    void listener_pushesToConnectedRecipientOnly() throws IOException {
        emitters.add(subscriber.getId(), subscriberTab);
        emitters.add(other.getId(), otherTab);

        listener.onMessage(deliveredRecord());

        await().atMost(Duration.ofSeconds(5))
                .untilAsserted(() -> then(subscriberTab).should().send(any(SseEventBuilder.class)));
        Notification saved = notificationRepository.findAll().getFirst();
        String sent = sentText(subscriberTab);
        assertThat(sent).contains("event:" + NotificationLiveEmitters.NOTIFICATION_EVENT + "\n",
                "id:" + saved.getId() + "\n");

        JsonNode data = jsonMapper.readTree(dataLine(sent));
        assertThat(data.get("notificationId").asLong()).isEqualTo(saved.getId());
        assertThat(data.get("type").asString()).isEqualTo("NEW_GROUP_PURCHASE");
        assertThat(data.get("groupPurchaseId").asLong()).isEqualTo(groupPurchase.getId());
        assertThat(data.get("message").asString()).isEqualTo(saved.getMessage());
        assertThat(data.get("createdAt").isString()).isTrue();
        assertThat(data.has("memberId")).isFalse();

        await().during(Duration.ofMillis(500)).atMost(Duration.ofSeconds(1))
                .untilAsserted(() -> then(otherTab).should(never()).send(any(SseEventBuilder.class)));
    }

    // 워커가 Stream에서 꺼낸 것과 같은 메시지를 만든다(XADD → XREADGROUP).
    private MapRecord<String, String, String> deliveredRecord() {
        streamRepository.add(NotificationOutboxMessage.from(outbox));
        StreamOperations<String, String, String> stream = redisTemplate.opsForStream();
        List<MapRecord<String, String, String>> records = stream.read(
                Consumer.from(NotificationStreamGroup.GROUP, "test-worker"),
                StreamReadOptions.empty().count(1),
                StreamOffset.create(NotificationStreamRepository.STREAM_KEY, ReadOffset.lastConsumed()));
        return records.getFirst();
    }

    // 보낸 이벤트를 SSE 글자로 만들어 본다.
    private String sentText(SseEmitter emitter) throws IOException {
        ArgumentCaptor<SseEventBuilder> event = ArgumentCaptor.forClass(SseEventBuilder.class);
        then(emitter).should().send(event.capture());
        StringBuilder text = new StringBuilder();
        for (DataWithMediaType item : event.getValue().build()) {
            text.append(item.getData());
        }
        return text.toString();
    }

    private String dataLine(String sseText) {
        return sseText.lines()
                .filter(line -> line.startsWith("data:"))
                .findFirst()
                .orElseThrow()
                .substring("data:".length());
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