package com.ttuk.notification;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.connection.stream.ReadOffset;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

// 알림 Stream의 컨슈머 그룹을 만든다. 워커가 시작할 때와, 그룹이 사라져 읽기가 NOGROUP으로 실패할 때 부른다.
@Slf4j
@Component
@RequiredArgsConstructor
public class NotificationStreamGroup {

    public static final String GROUP = "notification-workers";

    private final StringRedisTemplate redisTemplate;

    // Stream이 없으면 함께 만든다(createGroup이 MKSTREAM을 붙임). 이미 있으면 그대로 둔다.
    // 시작 위치는 처음(0)부터: 그룹을 다시 만드는 사이 들어온 메시지도 놓치지 않고, 중복은 알림 UNIQUE가 거른다.
    public void createIfAbsent() {

        try {
            redisTemplate.opsForStream().createGroup(NotificationStreamRepository.STREAM_KEY, ReadOffset.from("0"), GROUP);
            log.info("알림 컨슈머 그룹 생성. stream={}, group={}", NotificationStreamRepository.STREAM_KEY, GROUP);
        } catch (DataAccessException e) {
            if(hasRedisError(e, "BUSYGROUP")){
                return;
            }
            throw e;
        }

    }

    public static boolean isNoGroup(Throwable e){
        return hasRedisError(e, "NOGROUP");
    }

    // Redis 오류 응답은 "BUSYGROUP Consumer Group name already exists"처럼 오류 코드로 시작한다.
    private static boolean hasRedisError(Throwable e, String code) {
        String message = NestedExceptionUtils.getMostSpecificCause(e).getMessage();
        return message != null && message.startsWith(code);
    }

}
