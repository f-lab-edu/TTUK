package com.ttuk.grouppurchase.live;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;

@Slf4j
@Component
@RequiredArgsConstructor
public class GroupPurchaseLiveSubscriber implements MessageListener {

    private final GroupPurchaseLiveEmitters emitters;
    private final JsonMapper jsonMapper;

    @Override
    public void onMessage(Message message, byte[] pattern) {

        String payload = new String(message.getBody(), StandardCharsets.UTF_8);
        try {
            JsonNode node = jsonMapper.readTree(payload);
            JsonNode groupPurchaseId = node.path("groupPurchaseId");
            JsonNode version = node.path("version");
            if (!groupPurchaseId.isIntegralNumber() || !version.isIntegralNumber()) {
                log.warn("실시간 메시지에 공동구매 id나 version이 없음. payload={}", payload);
                return;
            }
            emitters.sendUpdate(groupPurchaseId.asLong(), version.asLong(), payload);
        } catch (RuntimeException e) {
            log.warn("실시간 메시지 처리 실패. payload={}", payload, e);
        }

    }


}
