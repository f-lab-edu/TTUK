package com.ttuk.notification;

// 아웃박스 한 행을 Stream에 보내는 데 필요한 값.
// 등록 트랜잭션이 이벤트로 발행하고(빠른 길), 릴레이는 PENDING 행을 이 모양으로 조회해(안전망) 같은 발행기에 넘긴다.
public record NotificationOutboxMessage(
        Long outboxId,
        Long groupPurchaseId,
        NotificationType type,
        String payload
) {

    public static NotificationOutboxMessage from(NotificationOutbox outbox) {
        return new NotificationOutboxMessage(outbox.getId(), outbox.getGroupPurchase().getId(), outbox.getType(), outbox.getPayload());
    }

}