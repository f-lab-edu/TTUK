package com.ttuk.global.sse;

// SSE 연결 목록이 구현한다. SseHeartbeat가 30초마다 모든 구현에 연결 유지 신호를 보내게 한다.
public interface SseHeartbeatTarget {

    void sendHeartbeat();

}