// src/main/java/com/ttuk/grouppurchase/dto/GroupPurchaseLiveMessage.java
package com.ttuk.grouppurchase.dto;

import com.ttuk.grouppurchase.GroupPurchaseChangeType;
import com.ttuk.grouppurchase.GroupPurchaseStatus;
import com.ttuk.grouppurchase.NextDiscount;
import com.ttuk.grouppurchase.redis.GroupPurchaseLiveState;

import java.time.LocalDateTime;
import java.util.Optional;

public record GroupPurchaseLiveMessage(

        Long groupPurchaseId,
        long version,
        GroupPurchaseChangeType eventType,
        GroupPurchaseStatus status,
        int currentHeadcount,
        int currentPrice,
        Integer nextDiscountIn,
        Integer nextPrice

) {

    // 연결 직후 스냅샷용. 변경 이벤트가 아니라서 eventType은 없고, Redis에 상태가 없으면 DB 상태로 본다.
    public static GroupPurchaseLiveMessage snapshot(Long groupPurchaseId, GroupPurchaseStatus dbStatus,
                                                   GroupPurchaseLiveState state, LocalDateTime now){

        return create(groupPurchaseId, null, dbStatus, state, now);
    }

    // 변경 이벤트 방송용. Redis에 상태가 없으면 이벤트 종류가 정한 상태로 본다.
    public static GroupPurchaseLiveMessage of(Long groupPurchaseId, GroupPurchaseChangeType eventType,
                                              GroupPurchaseLiveState state, LocalDateTime now){

        return create(groupPurchaseId, eventType, eventType.statusWhenMissing(), state, now);

    }

    private static GroupPurchaseLiveMessage create(Long groupPurchaseId, GroupPurchaseChangeType eventType,
                                                   GroupPurchaseStatus statusWhenMissing, GroupPurchaseLiveState state,
                                                   LocalDateTime now){

        GroupPurchaseStatus savedStatus = state.status() == null ? statusWhenMissing : state.status();
        GroupPurchaseStatus status = savedStatus.displayedAt(state.closeAt(), now);
        int currentHeadcount = state.headcountOrZero();

        Integer nextDiscountIn = null;
        Integer nextPrice = null;
        if(status == GroupPurchaseStatus.OPEN){
            Optional<NextDiscount> next = state.discountPolicy().nextDiscount(currentHeadcount, state.maxHeadcount());
            if(next.isPresent()){
                NextDiscount discount = next.get();
                nextDiscountIn = discount.remainingHeadcount();
                nextPrice = discount.price();
            }
        }
        return new GroupPurchaseLiveMessage(
                groupPurchaseId, state.version(), eventType, status, currentHeadcount,
                state.priceOrBasePrice(), nextDiscountIn, nextPrice);

    }

}