package com.ttuk.grouppurchase.live;

import com.ttuk.grouppurchase.redis.GroupPurchaseRedisKeys;
import com.ttuk.support.TestcontainersConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Import(TestcontainersConfig.class)
class GroupPurchaseLiveSubscriberIntegrationTest {

    private static final long GROUP_PURCHASE_ID = 950L;
    private static final long VERSION = 1764208800124L;

    @Autowired
    GroupPurchaseLiveEmitters emitters;
    @Autowired
    StringRedisTemplate redisTemplate;

    private final RecordingSseEmitter emitter = new RecordingSseEmitter();

    @BeforeEach
    void connect() {
        emitters.add(GROUP_PURCHASE_ID, emitter);
    }

    @AfterEach
    void disconnect() {
        emitter.completionCallback.run();
    }

    @Test
    @DisplayName("채널에 발행된 메시지는 그 공동구매에 연결된 화면으로 받은 JSON 그대로 전달된다")
    void deliverToConnection() throws InterruptedException {
        String payload = message(GROUP_PURCHASE_ID);

        redisTemplate.convertAndSend(GroupPurchaseRedisKeys.EVENTS_CHANNEL, payload);

        assertThat(emitter.sent.poll(5, TimeUnit.SECONDS))
                .contains("event:update\n", "id:" + VERSION + "\n", payload);
    }

    @Test
    @DisplayName("다른 공동구매의 메시지는 전달하지 않는다")
    void otherGroupPurchase() throws InterruptedException {
        redisTemplate.convertAndSend(GroupPurchaseRedisKeys.EVENTS_CHANNEL, message(GROUP_PURCHASE_ID + 1));

        assertThat(emitter.sent.poll(1, TimeUnit.SECONDS)).isNull();
    }

    @Test
    @DisplayName("공동구매 id나 version이 없는 메시지는 버린다")
    void invalidMessage() throws InterruptedException {
        redisTemplate.convertAndSend(GroupPurchaseRedisKeys.EVENTS_CHANNEL, "{\"version\":" + VERSION + "}");
        redisTemplate.convertAndSend(GroupPurchaseRedisKeys.EVENTS_CHANNEL, "{\"groupPurchaseId\":" + GROUP_PURCHASE_ID + "}");

        assertThat(emitter.sent.poll(1, TimeUnit.SECONDS)).isNull();
    }

    private String message(long groupPurchaseId) {
        return "{\"groupPurchaseId\":" + groupPurchaseId + ",\"version\":" + VERSION
                + ",\"eventType\":\"JOINED\",\"status\":\"OPEN\",\"currentHeadcount\":13,\"currentPrice\":2850}";
    }
}