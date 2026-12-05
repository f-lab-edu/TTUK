package com.ttuk.notification.dto;

import com.ttuk.notification.NotificationType;

import java.time.LocalDateTime;

public record NotificationLiveMessage(

        Long notificationId,
        NotificationType type,
        Long groupPurchaseId,
        String message,
        LocalDateTime createdAt

) {

    public static NotificationLiveMessage from(NotificationLiveRow row) {
        return new NotificationLiveMessage(row.notificationId(), row.type(), row.groupPurchaseId(), row.message(), row.createdAt());
    }

}
