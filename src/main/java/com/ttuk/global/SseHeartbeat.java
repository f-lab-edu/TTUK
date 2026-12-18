package com.ttuk.global;

import com.ttuk.global.sse.SseHeartbeatTarget;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.TimeUnit;

// 30초마다 모든 SSE 연결 목록(공동구매 실시간 방송·알림)에 주석 줄을 보낸다.
// 중간 장비(프록시)가 조용한 연결을 끊지 않게 하고, 떠난 화면을 목록에서 걸러낸다.
// 연결 목록마다 작업을 따로 두면 스케줄러 스레드가 하나씩 늘어서 하나로 합쳤다.
@Component
@RequiredArgsConstructor
public class SseHeartbeat {

    private final List<SseHeartbeatTarget> targets;

    @Scheduled(fixedRate = 30, timeUnit = TimeUnit.SECONDS)
    public void sendHeartbeat() {
        for (SseHeartbeatTarget target : targets) {
            target.sendHeartbeat();
        }
    }

}
