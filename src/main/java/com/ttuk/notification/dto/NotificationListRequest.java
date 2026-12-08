package com.ttuk.notification.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;

public record NotificationListRequest(

        Boolean unreadOnly,

        @Positive
        Long cursor,

        @Min(1) @Max(50)
        Integer size

) {

    private static final int DEFAULT_SIZE = 20;

    public NotificationListRequest {

        if(unreadOnly == null){
            unreadOnly = false;
        }
        if(size == null){
            size = DEFAULT_SIZE;
        }

    }

}
