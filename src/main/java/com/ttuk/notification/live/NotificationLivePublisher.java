package com.ttuk.notification.live;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class NotificationLivePublisher {

    public static final String CHANNEL = "notification:events";
    private final StringRedisTemplate redisTemplate;

    // 화면 띄우기는 되면 좋은 일이라 실패해도 예외를 밖으로 던지지 않는다. 알림은 이미 알림함에 저장돼 있다.
    public void publish(Long outboxId){

        try {
            redisTemplate.convertAndSend(CHANNEL, String.valueOf(outboxId));
        } catch (RuntimeException e) {
            log.warn("알림 SSE 발행 실패: 화면 팝업만 빠지고 알림함에는 있음. outboxId={}", outboxId, e);
        }

    }

}
