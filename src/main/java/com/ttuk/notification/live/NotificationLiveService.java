package com.ttuk.notification.live;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.time.Duration;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class NotificationLiveService {

    public static final String CONNECTED_EVENT = "connected";
    private static final Duration CONNECTION_TIMEOUT = Duration.ofMinutes(30);

    private final NotificationLiveEmitters emitters;
    private final JsonMapper jsonMapper;

    // 등록을 connected보다 먼저 한다. 그래야 connected를 보내는 사이에 저장된 알림도 이 연결로 온다.
    // 연결이 끊긴 동안의 알림은 다시 보내지 않는다. 화면은 다시 연결한 뒤 알림 목록 API로 따라잡는다.
    public SseEmitter connect(Long memberId) throws IOException {
        SseEmitter emitter = new SseEmitter(CONNECTION_TIMEOUT.toMillis());
        emitters.add(memberId, emitter);
        try {
            emitter.send(SseEmitter.event()
                    .name(CONNECTED_EVENT)
                    .data(jsonMapper.writeValueAsString(Map.of("memberId", memberId))));
        } catch (IOException | RuntimeException e) {
            emitters.remove(memberId, emitter);
            throw e;
        }
        return emitter;
    }

}