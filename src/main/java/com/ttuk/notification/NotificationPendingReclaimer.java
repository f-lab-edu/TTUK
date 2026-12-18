package com.ttuk.notification;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.data.domain.Range;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.PendingMessage;
import org.springframework.data.redis.connection.stream.PendingMessages;
import org.springframework.data.redis.core.StreamOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;

// 처리 중 목록(PEL)에 오래 남은 알림 메시지를 이 서버로 가져와 다시 처리한다.
// 저장 중 DB 장애로 ACK하지 못했거나, 메시지를 가져간 서버가 죽은 경우를 줍는다.
// 전달 횟수가 늘수록 다시 가져올 때까지 더 오래 기다려, 몇 분짜리 DB 장애에 시도를 다 써 버리지 않게 한다.
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnBooleanProperty(name = "ttuk.notification.worker.enabled", matchIfMissing = true)
public class NotificationPendingReclaimer {

    // 메시지 하나를 처리하는 시간보다 넉넉해야 한다. 짧으면 아직 처리 중인 메시지를 다른 서버가 가져가 같이 처리한다.
    // 실제 처리 시간은 NotificationProcessor의 elapsedMs 로그로 확인한다.
    static final Duration MIN_IDLE = Duration.ofMinutes(5);
    static final long MAX_DELIVERY_COUNT = 5;
    private static final int BATCH_SIZE = 100;

    private final StringRedisTemplate redisTemplate;
    private final NotificationStreamListener listener;

    // 메시지마다 처리 직전에 XCLAIM한다. 한꺼번에 가져오면 뒤 메시지가 기다리는 동안 다른 서버가 또 가져갈 수 있다.
    // XCLAIM에도 같은 기다림을 주므로, 다른 서버가 먼저 가져간 메시지는 빈 결과로 돌아온다.
    @Scheduled(fixedDelay = 30, timeUnit = TimeUnit.SECONDS)
    public void reclaim() {
        StreamOperations<String, String, String> stream = redisTemplate.opsForStream();
        String consumer = NotificationWorkerConfig.consumerName();
        try {
            PendingMessages candidates = stream.pending(NotificationStreamRepository.STREAM_KEY,
                    NotificationStreamGroup.GROUP, Range.unbounded(), BATCH_SIZE, MIN_IDLE);

            for (PendingMessage candidate : candidates) {
                Duration wait = retryWait(candidate.getTotalDeliveryCount());
                if (candidate.getElapsedTimeSinceLastDelivery().compareTo(wait) < 0) {
                    continue;
                }

                List<MapRecord<String, String, String>> claimed = stream.claim(NotificationStreamRepository.STREAM_KEY,
                        NotificationStreamGroup.GROUP, consumer, wait, candidate.getId());
                if (claimed.isEmpty()) {
                    continue;
                }

                MapRecord<String, String, String> record = claimed.getFirst();
                if (candidate.getTotalDeliveryCount() >= MAX_DELIVERY_COUNT) {
                    giveUp(stream, record, candidate.getTotalDeliveryCount());
                    continue;
                }
                listener.onMessage(record);
            }
        } catch (RuntimeException e) {
            log.warn("알림 메시지 다시 처리 중단: 다음 회차에 다시 시도", e);
        }
    }

    // 전달 1번 5분, 2번 10분, 3번 20분, 4번 40분, 5번(포기) 80분. 정산 재시도처럼 두 배씩 늘리고 한도에서 멈춘다.
    static Duration retryWait(long deliveryCount) {
        long doublings = Math.min(Math.max(deliveryCount - 1, 0), MAX_DELIVERY_COUNT - 1);
        return MIN_IDLE.multipliedBy(1L << doublings);
    }

    // 원본은 notification_outbox에 남아 있어서, 그 행을 PENDING으로 바꾸면 아웃박스 다시 보내기가 새 메시지로 넣는다.
    private void giveUp(StreamOperations<String, String, String> stream,
                        MapRecord<String, String, String> record, long deliveryCount) {
        log.error("알림 메시지 다시 처리 포기(전달 {}번). outboxId={}, groupPurchaseId={}, recordId={} "
                        + "- notification_outbox 상태를 PENDING으로 바꾸면 다시 보냄",
                deliveryCount, record.getValue().get("outboxId"), record.getValue().get("groupPurchaseId"),
                record.getId());
        stream.acknowledge(NotificationStreamGroup.GROUP, record);
    }

}