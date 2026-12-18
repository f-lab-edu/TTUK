package com.ttuk.notification;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

@Slf4j
@Component
@RequiredArgsConstructor
public class NotificationOutboxRelay {

    public static final int MAX_RELAY_FAILURES = 5;
    private static final Duration RETRY_AFTER = Duration.ofMinutes(1);
    private static final Duration RELAY_RETRY_BASE = Duration.ofMinutes(1);
    private static final int BATCH_SIZE = 100;

    private final NotificationOutboxRepository outboxRepository;
    private final NotificationOutboxPublisher publisher;
    private final Clock clock;

    // 바로 보내기가 실패해 PENDING으로 남은 아웃박스를 다시 Stream에 넣는다.
    // 만든 지 1분이 지난 것만 본다. 방금 등록돼 바로 보내기가 아직 진행 중인 행과 겹치지 않게.
    @Scheduled(fixedDelay = 30, timeUnit = TimeUnit.SECONDS)
    public void relayPending(){

        LocalDateTime now = LocalDateTime.now(clock);
        List<NotificationOutboxMessage> targets = outboxRepository.findRelayTargets(
                now.minus(RETRY_AFTER), MAX_RELAY_FAILURES, now, Limit.of(BATCH_SIZE));
        if(targets.isEmpty()){
            return;
        }

        log.info("PENDING 알림 다시 보내기 시작. count={}", targets.size());
        for(NotificationOutboxMessage message : targets){
            try {
                publisher.publish(message);
            } catch (RuntimeException e) {
                // 한 건이 실패하면 Redis나 DB가 안 되는 상황일 가능성이 커서 나머지도 실패한다. 이번 회차는 멈춘다.
                // 실패한 행은 다음 시도 시각을 미뤄 두므로, 다음 회차에는 뒤의 행이 먼저 나가 한 행이 전체를 막지 않는다.
                log.warn("알림 다시 보내기 실패: 간격을 늘려 다시 시도. outboxId={}", message.outboxId(), e);
                recordFailure(message.outboxId());
                return;
            }
        }

    }

    // 정산 재시도와 같은 방식으로 1·2·4·8·16분 뒤에 다시 시도하고, 한도에 걸리면 더 보내지 않는다.
    // 기록마저 실패하면(DB 장애) 횟수는 그대로라 다음 회차에 같은 행을 다시 시도한다.
    private void recordFailure(Long outboxId) {

        try {
            Optional<NotificationOutbox> found = outboxRepository.findById(outboxId);
            if (found.isEmpty()) {
                return;
            }
            int retryCount = found.get().getRetryCount();
            LocalDateTime now = LocalDateTime.now(clock);
            long multiplier = 1L << Math.min(retryCount, MAX_RELAY_FAILURES);
            LocalDateTime nextRetryAt = now.plus(RELAY_RETRY_BASE.multipliedBy(multiplier));

            if (outboxRepository.recordRelayFailure(outboxId, nextRetryAt, now) == 1
                    && retryCount + 1 >= MAX_RELAY_FAILURES) {
                log.error("알림 다시 보내기 한도 도달: 더 이상 자동으로 보내지 않음. 직접 확인 필요. outboxId={}", outboxId);
            }
        } catch (RuntimeException recordFailure) {
            log.warn("알림 다시 보내기 실패 기록 실패. outboxId={}", outboxId, recordFailure);
        }

    }

}