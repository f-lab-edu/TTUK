package com.ttuk.notification;

import com.ttuk.notification.live.NotificationLivePublisher;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.stream.StreamListener;
import org.springframework.stereotype.Component;

import java.util.Map;

// 컨테이너가 꺼낸 Stream 메시지 하나를 알림으로 저장하고, 저장이 끝난 뒤에만 처리 완료(ACK)로 표시한다.
// 예외를 밖으로 던지지 않는다. 던지면 컨테이너가 그 예외를 구독 전체의 문제로 다루기 때문이다.
@Slf4j
@Component
@RequiredArgsConstructor
public class NotificationStreamListener implements StreamListener<String, MapRecord<String, String, String>> {

    private final NotificationProcessor processor;
    private final StringRedisTemplate redisTemplate;
    private final NotificationLivePublisher livePublisher;

    @Override
    public void onMessage(MapRecord<String, String, String> record) {

        try {
            NotificationOutboxMessage message = toMessage(record);
            processor.process(message);
            acknowledge(record);
            livePublisher.publish(message.outboxId());
        } catch (InvalidNotificationMessageException e) {
            log.error("처리할 수 없는 알림 메시지라 처리 완료로 넘김. recordId={}", record.getId(), e);
            acknowledge(record);
        } catch (RuntimeException e) {
            log.warn("알림 메시지 처리 실패: ACK하지 않아 다시 처리됨. recordId={}", record.getId(), e);
        }

    }

    // NotificationStreamRepository.add가 넣은 필드를 그대로 읽는다.
    private NotificationOutboxMessage toMessage(MapRecord<String, String, String> record) {

        Map<String, String> fields = record.getValue();
        try {

            return new NotificationOutboxMessage(
                    Long.valueOf(required(fields, "outboxId")),
                    Long.valueOf(required(fields, "groupPurchaseId")),
                    NotificationType.valueOf(required(fields, "type")),
                    required(fields, "payload"));

        } catch (IllegalArgumentException e) {
            throw new InvalidNotificationMessageException("Stream 메시지 필드가 잘못됨. recordId=" + record.getId(), e);
        }

    }



    private String required(Map<String, String> fields, String name){
        String value = fields.get(name);
        if (value == null) {
            throw new IllegalArgumentException("필드 없음: " + name);
        }
        return value;
    }

    // ACK가 실패해도(Redis 순간 장애) 메시지는 처리 중 목록에 남아 다시 처리되고, 알림 UNIQUE가 중복을 거른다.
    private void acknowledge(MapRecord<String, String, String> record){

        try {
            redisTemplate.opsForStream().acknowledge(NotificationStreamGroup.GROUP, record);
        } catch (RuntimeException e) {
            log.warn("알림 메시지 ACK 실패: 다시 처리됨. recordId={}", record.getId(), e);
        }

    }

}
