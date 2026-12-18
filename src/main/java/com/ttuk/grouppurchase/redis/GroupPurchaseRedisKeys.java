package com.ttuk.grouppurchase.redis;

public final class GroupPurchaseRedisKeys {

    public static final String EVENTS_CHANNEL = "group_purchase:events";

    private GroupPurchaseRedisKeys() {
    }

    public static String meta(Long groupPurchaseId) {
        return key(groupPurchaseId, "meta");
    }

    public static String headcount(Long groupPurchaseId) {
        return key(groupPurchaseId, "headcount");
    }

    public static String price(Long groupPurchaseId) {
        return key(groupPurchaseId, "price");
    }

    public static String participants(Long groupPurchaseId) {
        return key(groupPurchaseId, "participants");
    }

    public static String status(Long groupPurchaseId) {
        return key(groupPurchaseId, "status");
    }

    public static String version(Long groupPurchaseId) {
        return key(groupPurchaseId, "version");
    }

    private static String key(Long groupPurchaseId, String field) {
        return "group_purchase:{" + groupPurchaseId + "}:" + field;
    }
}