package com.ttuk.participation;

import com.ttuk.grouppurchase.GroupPurchaseStatus;

public enum MyParticipationStatus {

    OPEN,
    CONFIRMED,
    CANCELED;

    public static MyParticipationStatus of(ParticipationStatus participationStatus, GroupPurchaseStatus displayedGroupPurchaseStatus) {

        if (participationStatus == ParticipationStatus.CANCELED || displayedGroupPurchaseStatus == GroupPurchaseStatus.CANCELED) {
            return CANCELED;
        }
        // 정산 전(마감 시각이 지난 DB OPEN)도 CONFIRMED로 보여 준다.
        // 단, 정산 대조에서 Redis 참여자에 없는 JOINED 참여는 CANCELED로 정리되므로 CONFIRMED가 CANCELED로 바뀔 수 있다.
        // (Redis 취소 후 DB 반영 실패, 참여 저장 전 취소처럼 사용자가 이미 취소를 요청한 경우뿐이라 그대로 둔다)
        if(displayedGroupPurchaseStatus == GroupPurchaseStatus.CLOSED){
            return CONFIRMED;
        }
        return OPEN;

    }

}
