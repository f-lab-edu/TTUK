package com.ttuk.grouppurchase;

import java.time.LocalDateTime;

public interface SellerFigureSource {

    Long groupPurchaseId();
    GroupPurchaseStatus status();
    LocalDateTime closeAt();
    int basePrice();
    Integer finalHeadcount();
    Integer finalPrice();

}
