package com.ttuk.global.sse;

import com.ttuk.grouppurchase.live.GroupPurchaseLiveEmitters;
import com.ttuk.notification.live.NotificationLiveEmitters;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import static org.mockito.BDDMockito.then;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.mock;

// DB·Redis 없이 SSE 관련 빈 세 개만 올린 작은 컨텍스트로 확인한다. 연결은 목(mock)이다.
public class SseShutdownTest {

    @Test
    @DisplayName("컨텍스트가 닫히기 시작하면 공동구매 방송·알림의 열린 연결을 모두 정상 종료한다")
    void contextClose_completesAllConnections() {

        AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext(SseShutdown.class, GroupPurchaseLiveEmitters.class, NotificationLiveEmitters.class);

        SseEmitter liveViewer = mock(SseEmitter.class);
        SseEmitter otherLiveViewer = mock(SseEmitter.class);
        SseEmitter notificationTab = mock(SseEmitter.class);

        context.getBean(GroupPurchaseLiveEmitters.class).add(7L, liveViewer);
        context.getBean(GroupPurchaseLiveEmitters.class).add(12L, otherLiveViewer);
        context.getBean(NotificationLiveEmitters.class).add(3L, notificationTab);

        context.close();

        then(liveViewer).should().complete();
        then(otherLiveViewer).should().complete();
        then(notificationTab).should().complete();

    }

    @Test
    @DisplayName("한 연결을 닫다 예외가 나도 나머지 연결은 닫는다")
    void closeFailure_doesNotStopOthers() {

        NotificationLiveEmitters emitters = new NotificationLiveEmitters();
        SseEmitter broken = mock(SseEmitter.class);
        SseEmitter alive = mock(SseEmitter.class);
        willThrow(new IllegalStateException("already completed")).given(broken).complete();
        emitters.add(3L, broken);
        emitters.add(3L, alive);

        emitters.closeAll();

        then(alive).should().complete();

    }

}
