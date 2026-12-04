package com.ttuk.notification.live;

import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

// 30초마다 모든 알림 연결에 SSE 주석 줄을 보낸다. 중간 장비(프록시)가 조용한 연결을 끊지 않게 하고, 떠난 화면을 목록에서 걸러낸다.
@Component
@RequiredArgsConstructor
public class NotificationLiveHeartbeat {

    private final NotificationLiveEmitters emitters;

    @Scheduled(fixedRate = 30, timeUnit = TimeUnit.SECONDS)
    public void sendHeartbeat() {
        emitters.sendHeartbeat();
    }

}