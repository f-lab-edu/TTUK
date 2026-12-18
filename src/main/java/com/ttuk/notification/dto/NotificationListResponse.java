package com.ttuk.notification.dto;

import java.util.List;

public record NotificationListResponse(

        long unreadCount,
        List<NotificationResponse> content,
        boolean hasNext,
        Long nextCursor

) {
}
