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

    public static GroupPurchaseLiveMessage of(Long groupPurchaseId, GroupPurchaseChangeType eventType,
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
                nextDiscountIn = next.get().remainingHeadcount();
                nextPrice = next.get().price();
            }

        }
        return new GroupPurchaseLiveMessage(
                groupPurchaseId, state.version(), eventType, status, currentHeadcount,
                state.priceOrBasePrice(), nextDiscountIn, nextPrice);

    }

}
