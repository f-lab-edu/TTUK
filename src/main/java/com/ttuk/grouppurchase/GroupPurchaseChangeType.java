// src/main/java/com/ttuk/grouppurchase/GroupPurchaseChangeType.java
package com.ttuk.grouppurchase;

public enum GroupPurchaseChangeType {

    JOINED(GroupPurchaseStatus.OPEN),
    LEFT(GroupPurchaseStatus.OPEN),
    JOIN_REVERTED(GroupPurchaseStatus.OPEN),
    CLOSED(GroupPurchaseStatus.CLOSED),
    CANCELED(GroupPurchaseStatus.CANCELED);

    private final GroupPurchaseStatus statusWhenMissing;

    GroupPurchaseChangeType(GroupPurchaseStatus statusWhenMissing) {
        this.statusWhenMissing = statusWhenMissing;
    }

    public GroupPurchaseStatus statusWhenMissing(){
        return statusWhenMissing;
    }

}