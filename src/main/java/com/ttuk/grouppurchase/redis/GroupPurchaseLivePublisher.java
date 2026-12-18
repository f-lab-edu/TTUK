package com.ttuk.grouppurchase.redis;

import com.ttuk.grouppurchase.dto.GroupPurchaseLiveMessage;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

@Component
@RequiredArgsConstructor
public class GroupPurchaseLivePublisher {

    private final StringRedisTemplate redisTemplate;
    private final JsonMapper jsonMapper;

    public void publish(GroupPurchaseLiveMessage message) {

        String payload = jsonMapper.writeValueAsString(message);
        redisTemplate.convertAndSend(GroupPurchaseRedisKeys.EVENTS_CHANNEL, payload);

    }

}
