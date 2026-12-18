package com.ttuk.grouppurchase.dto;

import com.ttuk.grouppurchase.DiscountPolicy;
import com.ttuk.grouppurchase.DiscountType;
import com.ttuk.grouppurchase.GroupPurchaseStatus;

import java.time.LocalDateTime;

public record GroupPurchaseDetailRow(
        Long groupPurchaseId,
        String title,
        String description,
        String unit,
        String categoryName,
        String sellerNickname,
        int basePrice,
        int floorPrice,
        DiscountType discountType,
        int discountValue,
        int discountStepSize,
        Integer maxHeadcount,
        LocalDateTime closeAt,
        GroupPurchaseStatus status,
        Integer finalHeadcount,
        Integer finalPrice
) {

    public DiscountPolicy discountPolicy() {
        return new DiscountPolicy(basePrice, floorPrice, discountType, discountValue, discountStepSize);
    }

    // 정산(CLOSED)이나 판매자 취소(CANCELED)로 끝나 DB에 최종 인원·단가가 기록된 공동구매인가.
    // 이때는 Redis 키가 마감 하루 뒤 사라져도 DB 값이 확정 기록이다.
    public boolean hasFinalFigures() {
        return status != GroupPurchaseStatus.OPEN && finalHeadcount != null && finalPrice != null;
    }

}