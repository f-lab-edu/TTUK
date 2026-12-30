package com.ttuk.global.sse;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.List;

// 서버가 내려가기 시작하면 열려 있는 모든 SSE 연결을 서버가 먼저 닫는다.
// SSE는 끝나지 않는 요청이라, 그대로 두면 처리 중인 요청을 기다리는 단계가 제한 시간 30초를 다 채운다.
// ContextClosedEvent는 그 기다리는 단계보다 먼저 발행된다. 화면(EventSource)은 끊기면 스스로 다시 연결한다.
@Slf4j
@Component
@RequiredArgsConstructor
public class SseShutdown {

    private final List<SseShutdownTarget> targets;

    @EventListener(ContextClosedEvent.class)
    public void closeConnections(){

        log.info("서버 종료 시작. 열린 SSE 연결을 닫는다.");
        for (SseShutdownTarget target : targets) {
            target.closeAll();
        }

    }

}
