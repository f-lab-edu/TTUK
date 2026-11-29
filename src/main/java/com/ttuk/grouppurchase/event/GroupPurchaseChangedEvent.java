package com.ttuk.grouppurchase.event;

import com.ttuk.grouppurchase.GroupPurchaseChangeType;

public record GroupPurchaseChangedEvent(

        Long groupPurchaseId,
        GroupPurchaseChangeType changeType

) {
}
