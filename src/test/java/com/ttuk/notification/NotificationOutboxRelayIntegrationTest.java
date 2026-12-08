package com.ttuk.notification;

import com.ttuk.category.Category;
import com.ttuk.category.CategoryRepository;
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
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Import(TestcontainersConfig.class)
class NotificationOutboxRelayIntegrationTest {

    private static final long FRESH_FOOD_ID = 1L;
    private static final String PAYLOAD = "{\"categoryId\":1,\"title\":\"대파 한 단\"}";

    @Autowired
    NotificationOutboxRelay relay;
    @Autowired
    NotificationOutboxRepository outboxRepository;
    @Autowired
    GroupPurchaseRepository groupPurchaseRepository;
    @Autowired
    CategoryRepository categoryRepository;
    @Autowired
    MemberRepository memberRepository;
    @Autowired
    StringRedisTemplate redisTemplate;
    @Autowired
    JdbcTemplate jdbcTemplate;
    @Autowired
    Clock clock;

    private GroupPurchase groupPurchase;

    @BeforeEach
    void setUp() {
        redisTemplate.delete(NotificationStreamRepository.STREAM_KEY);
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

    @AfterEach
    void cleanUp() {
        redisTemplate.delete(NotificationStreamRepository.STREAM_KEY);
        outboxRepository.deleteAll();
        groupPurchaseRepository.deleteAll();
        memberRepository.deleteAll();
    }

    @Test
    @DisplayName("만든 지 1분이 지난 PENDING은 다시 Stream에 넣고 PUBLISHED로 표시한다")
    void relayPending_oldPending() {
        NotificationOutbox outbox = savePending();
        ageCreatedAt(outbox, 2);

        relay.relayPending();

        List<MapRecord<String, Object, Object>> messages = streamMessages();
        assertThat(messages).hasSize(1);
        assertThat(messages.get(0).getValue())
                .containsEntry("outboxId", String.valueOf(outbox.getId()))
                .containsEntry("type", "NEW_GROUP_PURCHASE")
                .containsEntry("groupPurchaseId", String.valueOf(groupPurchase.getId()));
        assertThat(statusOf(outbox)).isEqualTo("PUBLISHED");
    }

    @Test
    @DisplayName("방금 만든 PENDING은 바로 보내기가 진행 중일 수 있어 건드리지 않는다")
    void relayPending_recentPending() {
        NotificationOutbox outbox = savePending();

        relay.relayPending();

        assertThat(streamMessages()).isEmpty();
        assertThat(statusOf(outbox)).isEqualTo("PENDING");
    }

    @Test
    @DisplayName("이미 PUBLISHED인 아웃박스는 다시 보내지 않는다")
    void relayPending_published() {
        NotificationOutbox outbox = savePending();
        ageCreatedAt(outbox, 2);
        jdbcTemplate.update("UPDATE notification_outbox SET status = 'PUBLISHED' WHERE id = ?", outbox.getId());

        relay.relayPending();

        assertThat(streamMessages()).isEmpty();
    }

    private NotificationOutbox savePending() {
        return outboxRepository.save(NotificationOutbox.builder()
                .groupPurchase(groupPurchase)
                .type(NotificationType.NEW_GROUP_PURCHASE)
                .payload(PAYLOAD)
                .build());
    }

    // 바로 보내기가 실패하고 시간이 흐른 상태를 만든다.
    private void ageCreatedAt(NotificationOutbox outbox, long minutes) {
        jdbcTemplate.update("UPDATE notification_outbox SET created_at = ? WHERE id = ?",
                LocalDateTime.now(clock).minusMinutes(minutes), outbox.getId());
    }

    private String statusOf(NotificationOutbox outbox) {
        return jdbcTemplate.queryForObject(
                "SELECT status FROM notification_outbox WHERE id = ?", String.class, outbox.getId());
    }

    private List<MapRecord<String, Object, Object>> streamMessages() {
        return redisTemplate.opsForStream().range(NotificationStreamRepository.STREAM_KEY, Range.unbounded());
    }

}