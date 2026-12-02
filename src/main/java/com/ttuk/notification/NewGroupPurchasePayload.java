package com.ttuk.notification;

// NEW_GROUP_PURCHASE 아웃박스의 payload 모양. 만들 때 JSON으로 바꾸고, 알림 워커가 같은 record로 읽는다.
public record NewGroupPurchasePayload(

        Long categoryId,
        String title

) {
}
