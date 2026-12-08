package com.ttuk.notification;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.connection.RedisStreamCommands;
import org.springframework.data.redis.connection.RedisStreamCommands.XAddOptions;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;

import java.util.LinkedHashMap;
import java.util.Map;

@Repository
@RequiredArgsConstructor
public class NotificationStreamRepository {

    public static final String STREAM_KEY = "notification:stream";
    private static final long MAX_LENGTH = 10_000;

    private final StringRedisTemplate redisTemplate;

    // payload는 아웃박스에 저장된 JSON 문자열 그대로 넣는다. 알림 종류마다 다른 값을 이 저장소가 알 필요가 없다.
    public RecordId add(NotificationOutboxMessage message) {

        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("outboxId", String.valueOf(message.outboxId()));
        fields.put("type", message.type().name());
        fields.put("groupPurchaseId", String.valueOf(message.groupPurchaseId()));
        fields.put("payload", message.payload());

        MapRecord<String, String, String> record = StreamRecords.newRecord().in(STREAM_KEY).ofMap(fields);

        return redisTemplate.opsForStream().add(record, XAddOptions.trim(RedisStreamCommands.TrimOptions.maxLen(MAX_LENGTH).approximate()));

    }

}