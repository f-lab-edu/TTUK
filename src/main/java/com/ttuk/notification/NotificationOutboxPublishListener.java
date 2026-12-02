package com.ttuk.notification;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Slf4j
@Component
@RequiredArgsConstructor
public class NotificationOutboxPublishListener {

    private final NotificationOutboxPublisher publisher;

    // 등록이 커밋된 직후 바로 보낸다. 실패해도 아웃박스가 PENDING으로 남아 다시 보내기(릴레이)가 처리하므로 로그만 남긴다. 예외를 던지면 이미 커밋된 등록 요청이 실패 응답을 받는다.
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void publish(NotificationOutboxMessage message) {

        try {
            publisher.publish(message);
        } catch (RuntimeException e) {
            log.warn("알림 바로 보내기 실패: 다시 보내기가 처리함. outboxId={}", message.outboxId(), e);
        }

    }


}
