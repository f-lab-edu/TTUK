package com.ttuk.notification.dto;

import com.ttuk.notification.NotificationType;

import java.time.LocalDateTime;

public record  NotificationResponse(

        Long notificationId,
        NotificationType type,
        Long groupPurchaseId,
        String message,
        boolean read,
        LocalDateTime createdAt

) {
}
