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
import java.util.concurrent.TimeUnit;

@Slf4j
@Component
@RequiredArgsConstructor
public class NotificationOutboxRelay {

    private static final Duration RETRY_AFTER = Duration.ofMinutes(1);
    private static final int BATCH_SIZE = 100;

    private final NotificationOutboxRepository outboxRepository;
    private final NotificationOutboxPublisher publisher;
    private final Clock clock;

    // 바로 보내기가 실패해 PENDING으로 남은 아웃박스를 다시 Stream에 넣는다.
    // 만든 지 1분이 지난 것만 본다. 방금 등록돼 바로 보내기가 아직 진행 중인 행과 겹치지 않게.
    @Scheduled(fixedDelay = 30, timeUnit = TimeUnit.SECONDS)
    public void relayPending(){

        LocalDateTime createdBefore = LocalDateTime.now(clock).minus(RETRY_AFTER);
        List<NotificationOutboxMessage> targets = outboxRepository.findRelayTargets(createdBefore, Limit.of(BATCH_SIZE));
        if(targets.isEmpty()){
            return;
        }

        log.info("PENDING 알림 다시 보내기 시작. count={}", targets.size());
        for(NotificationOutboxMessage message : targets){
            try {
                publisher.publish(message);
            } catch (RuntimeException e) {
                // 한 건이 실패하면 Redis나 DB가 안 되는 상황일 가능성이 커서 나머지도 실패한다. 이번 회차는 멈추고, 남은 행은 PENDING 그대로 다음 회차에 다시 시도한다.
                log.warn("알림 다시 보내기 실패: 다음 회차에 다시 시도. outboxId={}", message.outboxId(), e);
                return;
            }
        }

    }

}
