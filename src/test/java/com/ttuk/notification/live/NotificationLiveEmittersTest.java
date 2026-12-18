package com.ttuk.notification.live;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyEmitter.DataWithMediaType;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter.SseEventBuilder;

import java.io.IOException;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.then;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;

// 실제 HTTP 연결 없이 목 연결로 확인한다. 등록할 때 달린 콜백은 ArgumentCaptor로 꺼내 직접 부른다.
class NotificationLiveEmittersTest {

    private final NotificationLiveEmitters emitters = new NotificationLiveEmitters();

    @Test
    @DisplayName("주석 줄은 모든 회원의 모든 연결에 보낸다")
    void sendHeartbeat() throws IOException {
        SseEmitter firstTab = mock(SseEmitter.class);
        SseEmitter secondTab = mock(SseEmitter.class);
        SseEmitter other = mock(SseEmitter.class);
        emitters.add(3L, firstTab);
        emitters.add(3L, secondTab);
        emitters.add(5L, other);

        emitters.sendHeartbeat();

        assertThat(sentText(firstTab)).startsWith(":").contains("keep-alive");
        assertThat(sentText(secondTab)).startsWith(":").contains("keep-alive");
        assertThat(sentText(other)).startsWith(":").contains("keep-alive");
    }

    @Test
    @DisplayName("보내다 IOException이 난 연결만 목록에서 빠지고, 마지막 연결이면 회원 칸도 지워진다")
    void sendFailure_removesOnlyFailedConnection() throws IOException {
        SseEmitter alive = mock(SseEmitter.class);
        SseEmitter closedTab = mock(SseEmitter.class);
        SseEmitter closedOnly = mock(SseEmitter.class);
        willThrow(new IOException("Broken pipe")).given(closedTab).send(any(SseEventBuilder.class));
        willThrow(new IOException("Broken pipe")).given(closedOnly).send(any(SseEventBuilder.class));
        emitters.add(3L, alive);
        emitters.add(3L, closedTab);
        emitters.add(5L, closedOnly);

        emitters.sendHeartbeat();
        emitters.sendHeartbeat();

        assertThat(emitters.connectionCount(3L)).isEqualTo(1);
        assertThat(emitters.connectionCount(5L)).isZero();
        then(alive).should(times(2)).send(any(SseEventBuilder.class));
        then(closedTab).should(times(1)).send(any(SseEventBuilder.class));
        then(closedTab).should(never()).complete();
    }

    @Test
    @DisplayName("완료·오류 콜백이 불리면 그 연결이 빠지고, 타임아웃이면 연결을 정상 종료한다")
    void callbacks() {
        SseEmitter completed = mock(SseEmitter.class);
        SseEmitter failed = mock(SseEmitter.class);
        SseEmitter timedOut = mock(SseEmitter.class);
        emitters.add(3L, completed);
        emitters.add(3L, failed);
        emitters.add(3L, timedOut);

        completionCallback(completed).run();
        errorCallback(failed).accept(new IOException("Broken pipe"));
        timeoutCallback(timedOut).run();

        assertThat(emitters.connectionCount(3L)).isEqualTo(1);
        then(timedOut).should().complete();
    }

    @Test
    @DisplayName("한 회원의 연결이 한도를 넘으면 가장 오래된 연결을 끊고 목록에서 뺀다")
    void add_overLimit_closesOldest() throws IOException {
        SseEmitter oldest = mock(SseEmitter.class);
        emitters.add(3L, oldest);
        for (int i = 1; i < NotificationLiveEmitters.MAX_CONNECTIONS_PER_MEMBER; i++) {
            emitters.add(3L, mock(SseEmitter.class));
        }
        then(oldest).should(never()).complete();

        SseEmitter newest = mock(SseEmitter.class);
        emitters.add(3L, newest);
        emitters.sendHeartbeat();

        assertThat(emitters.connectionCount(3L)).isEqualTo(NotificationLiveEmitters.MAX_CONNECTIONS_PER_MEMBER);
        then(oldest).should().complete();
        then(oldest).should(never()).send(any(SseEventBuilder.class));
        then(newest).should().send(any(SseEventBuilder.class));
    }

    // 보낸 이벤트를 SSE 글자로 만들어 본다. 주석 줄이면 ":keep-alive"로 시작한다.
    private String sentText(SseEmitter emitter) throws IOException {
        ArgumentCaptor<SseEventBuilder> event = ArgumentCaptor.forClass(SseEventBuilder.class);
        then(emitter).should().send(event.capture());
        StringBuilder text = new StringBuilder();
        for (DataWithMediaType item : event.getValue().build()) {
            text.append(item.getData());
        }
        return text.toString();
    }

    private Runnable completionCallback(SseEmitter emitter) {
        ArgumentCaptor<Runnable> callback = ArgumentCaptor.forClass(Runnable.class);
        then(emitter).should().onCompletion(callback.capture());
        return callback.getValue();
    }

    private Runnable timeoutCallback(SseEmitter emitter) {
        ArgumentCaptor<Runnable> callback = ArgumentCaptor.forClass(Runnable.class);
        then(emitter).should().onTimeout(callback.capture());
        return callback.getValue();
    }

    @SuppressWarnings("unchecked")
    private Consumer<Throwable> errorCallback(SseEmitter emitter) {
        ArgumentCaptor<Consumer<Throwable>> callback = ArgumentCaptor.forClass(Consumer.class);
        then(emitter).should().onError(callback.capture());
        return callback.getValue();
    }

}