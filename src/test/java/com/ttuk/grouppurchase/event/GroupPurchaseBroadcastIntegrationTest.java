package com.ttuk.grouppurchase.event;

import com.ttuk.grouppurchase.DiscountType;
import com.ttuk.grouppurchase.GroupPurchaseChangeType;
import com.ttuk.grouppurchase.redis.GroupPurchaseRedisKeys;
import com.ttuk.grouppurchase.redis.GroupPurchaseRedisRepository;
import com.ttuk.support.TestcontainersConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Import(TestcontainersConfig.class)
class GroupPurchaseBroadcastIntegrationTest {

    private static final long GROUP_PURCHASE_ID = 940L;

    @Autowired
    ApplicationEventPublisher eventPublisher;
    @Autowired
    TransactionTemplate transactionTemplate;
    @Autowired
    GroupPurchaseRedisRepository groupPurchaseRedisRepository;
    @Autowired
    RedisConnectionFactory connectionFactory;
    @Autowired
    StringRedisTemplate redisTemplate;
    @Autowired
    JsonMapper jsonMapper;
    @Autowired
    Clock clock;

    private final BlockingQueue<String> received = new LinkedBlockingQueue<>();
    private RedisMessageListenerContainer container;

    @BeforeEach
    void subscribe() {
        container = new RedisMessageListenerContainer();
        container.setConnectionFactory(connectionFactory);
        container.addMessageListener(
                (message, pattern) -> received.add(new String(message.getBody(), StandardCharsets.UTF_8)),
                new ChannelTopic(GroupPurchaseRedisKeys.EVENTS_CHANNEL));
        container.afterPropertiesSet();
        container.start();
    }

    @AfterEach
    void cleanUp() throws Exception {
        container.destroy();
        Set<String> keys = redisTemplate.keys("group_purchase:*");
        redisTemplate.delete(keys);
    }

    @Test
    @DisplayName("트랜잭션 없이 발행한 변경 이벤트는 바로 방송된다")
    void broadcastWithoutTransaction() throws InterruptedException {
        initialize();
        groupPurchaseRedisRepository.join(GROUP_PURCHASE_ID, 1L);
        groupPurchaseRedisRepository.join(GROUP_PURCHASE_ID, 2L);

        eventPublisher.publishEvent(new GroupPurchaseChangedEvent(GROUP_PURCHASE_ID, GroupPurchaseChangeType.JOINED));

        JsonNode message = jsonMapper.readTree(received.poll(5, TimeUnit.SECONDS));
        assertThat(message.get("groupPurchaseId").asLong()).isEqualTo(GROUP_PURCHASE_ID);
        assertThat(message.get("eventType").asString()).isEqualTo("JOINED");
        assertThat(message.get("status").asString()).isEqualTo("OPEN");
        assertThat(message.get("currentHeadcount").asInt()).isEqualTo(2);
        assertThat(message.get("currentPrice").asInt()).isEqualTo(3000);
        assertThat(message.get("nextDiscountIn").asInt()).isEqualTo(8);
        assertThat(message.get("nextPrice").asInt()).isEqualTo(2850);
    }

    @Test
    @DisplayName("방송할 때마다 version이 커진다")
    void versionIncreases() throws InterruptedException {
        initialize();

        eventPublisher.publishEvent(new GroupPurchaseChangedEvent(GROUP_PURCHASE_ID, GroupPurchaseChangeType.JOINED));
        eventPublisher.publishEvent(new GroupPurchaseChangedEvent(GROUP_PURCHASE_ID, GroupPurchaseChangeType.LEFT));

        long first = jsonMapper.readTree(received.poll(5, TimeUnit.SECONDS)).get("version").asLong();
        long second = jsonMapper.readTree(received.poll(5, TimeUnit.SECONDS)).get("version").asLong();
        assertThat(second).isEqualTo(first + 1);
    }

    @Test
    @DisplayName("트랜잭션 안에서 발행하면 커밋된 뒤 방송된다")
    void broadcastAfterCommit() throws InterruptedException {
        initialize();

        transactionTemplate.executeWithoutResult(status -> eventPublisher.publishEvent(
                new GroupPurchaseChangedEvent(GROUP_PURCHASE_ID, GroupPurchaseChangeType.CANCELED)));

        JsonNode message = jsonMapper.readTree(received.poll(5, TimeUnit.SECONDS));
        assertThat(message.get("eventType").asString()).isEqualTo("CANCELED");
    }

    @Test
    @DisplayName("트랜잭션이 롤백되면 방송하지 않는다")
    void noBroadcastOnRollback() throws InterruptedException {
        initialize();

        transactionTemplate.executeWithoutResult(status -> {
            eventPublisher.publishEvent(
                    new GroupPurchaseChangedEvent(GROUP_PURCHASE_ID, GroupPurchaseChangeType.CANCELED));
            status.setRollbackOnly();
        });

        assertThat(received.poll(1, TimeUnit.SECONDS)).isNull();
    }

    @Test
    @DisplayName("Redis에 공동구매 키가 없으면 방송하지 않는다")
    void noBroadcastWithoutRedisState() throws InterruptedException {
        eventPublisher.publishEvent(new GroupPurchaseChangedEvent(GROUP_PURCHASE_ID, GroupPurchaseChangeType.JOINED));

        assertThat(received.poll(1, TimeUnit.SECONDS)).isNull();
    }

    private void initialize() {
        groupPurchaseRedisRepository.initialize(new GroupPurchaseCreatedEvent(
                GROUP_PURCHASE_ID, 1L, "대파 한 단",
                3000, 2500, DiscountType.RATE, 5, 10, 50,
                LocalDateTime.now(clock).plusDays(3).withNano(0)));
    }
}