package com.ttuk.grouppurchase.live;

import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyEmitter.DataWithMediaType;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.function.Consumer;

// 실제 HTTP 연결 없이, 보낸 내용과 등록된 종료 콜백을 기록하는 테스트용 연결
class RecordingSseEmitter extends SseEmitter {

    final BlockingQueue<String> sent = new LinkedBlockingQueue<>();
    volatile boolean failOnSend;
    volatile boolean completed;
    Runnable completionCallback;
    Runnable timeoutCallback;
    Consumer<Throwable> errorCallback;

    @Override
    public void send(SseEventBuilder builder) throws IOException {
        if (failOnSend) {
            throw new IOException("Broken pipe");
        }
        StringBuilder text = new StringBuilder();
        for (DataWithMediaType item : builder.build()) {
            text.append(item.getData());
        }
        sent.add(text.toString());
    }

    @Override
    public void onCompletion(Runnable callback) {
        this.completionCallback = callback;
    }

    @Override
    public void onTimeout(Runnable callback) {
        this.timeoutCallback = callback;
    }

    @Override
    public void onError(Consumer<Throwable> callback) {
        this.errorCallback = callback;
    }

    @Override
    public void complete() {
        this.completed = true;
    }
}