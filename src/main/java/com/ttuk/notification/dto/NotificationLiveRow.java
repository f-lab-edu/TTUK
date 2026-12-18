package com.ttuk.notification.dto;

import com.ttuk.notification.NotificationType;

import java.time.LocalDateTime;

// 화면에 띄울 알림 한 줄. memberId는 어느 연결로 보낼지 고르는 데만 쓰고 화면엔 보내지 않는다.
public record NotificationLiveRow(

        Long notificationId,
        Long memberId,
        NotificationType type,
        Long groupPurchaseId,
        String message,
        LocalDateTime createdAt

) {
}