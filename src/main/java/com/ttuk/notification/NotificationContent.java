package com.ttuk.notification;

public record NotificationContent(

        Long outboxId,
        Long groupPurchaseId,
        NotificationType type,
        String message

) {
}
