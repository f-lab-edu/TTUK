package com.ttuk.category.dto;

// 구독 한 건: 다음 묶음을 읽을 기준(subscriptionId)과 알림 받을 회원(memberId).
public record CategorySubscriber(

        Long subscriptionId,
        Long memberId

) {
}
