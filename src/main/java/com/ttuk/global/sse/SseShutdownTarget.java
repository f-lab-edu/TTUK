package com.ttuk.global.sse;

// SSE 연결 목록이 구현한다. 서버가 내려가기 시작하면 SseShutdown이 모든 구현의 연결을 닫게 한다.
public interface SseShutdownTarget {

    void closeAll();

}
