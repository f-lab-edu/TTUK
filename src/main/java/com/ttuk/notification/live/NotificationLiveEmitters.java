package com.ttuk.notification.live;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

// 이 서버에 열린 알림 SSE 연결을 회원별로 들고 있다. 탭을 여러 개 열면 한 회원에 연결이 여러 개다.
// 공동구매 실시간 방송(GroupPurchaseLiveEmitters)과 같은 방식이고, 키만 회원 id다.
@Slf4j
@Component
public class NotificationLiveEmitters {

    public static final String NOTIFICATION_EVENT = "notification";
    private static final String HEARTBEAT_COMMENT = "keep-alive";
    private final Map<Long, Set<SseEmitter>> emitters = new ConcurrentHashMap<>();

    // 이벤트 id는 알림 번호다. 같은 알림이 다시 처리돼 한 번 더 와도 화면이 id로 거를 수 있다.
    public void sendNotification(Long memberId, long notificationId, String data){

        Set<SseEmitter> connected = emitters.get(memberId);
        if(connected == null){
            return;
        }
        for(SseEmitter emitter : connected){
            trySend(memberId, emitter, SseEmitter.event()
                    .name(NOTIFICATION_EVENT)
                    .id(String.valueOf(notificationId))
                    .data(data));
        }

    }

    // 지금 이 서버에 연결된 회원들. 복사본이라 돌려준 뒤 연결이 늘거나 줄어도 영향이 없다.
    public Set<Long> connectedMemberIds() {
        return Set.copyOf(emitters.keySet());
    }

    // 완료·타임아웃·오류 콜백은 여기서만 등록한다. 다른 곳에서 콜백을 더 달지 않는다.
    public void add(Long memberId, SseEmitter emitter) {
        emitters.compute(memberId, (id, connected) -> {
            Set<SseEmitter> result = connected == null ? ConcurrentHashMap.newKeySet() : connected;
            result.add(emitter);
            return result;
        });
        emitter.onCompletion(() -> remove(memberId, emitter));
        emitter.onTimeout(emitter::complete);
        emitter.onError(e -> remove(memberId, emitter));
    }

    public void sendHeartbeat() {
        emitters.forEach((memberId, connected) -> {
            for (SseEmitter emitter : connected) {
                trySend(memberId, emitter, SseEmitter.event().comment(HEARTBEAT_COMMENT));
            }
        });
    }

    public int connectionCount(Long memberId) {
        Set<SseEmitter> connected = emitters.get(memberId);
        return connected == null ? 0 : connected.size();
    }

    // 보내다 IOException이 나면(화면이 떠남) 목록에서만 뺀다. 연결 마무리는 서블릿 컨테이너의 오류 알림을 받은 Spring MVC가 한다.
    // IllegalStateException은 이미 끝난 연결에 보냈거나 쓰기 중 다른 오류가 난 경우다.
    private void trySend(Long memberId, SseEmitter emitter, SseEmitter.SseEventBuilder event) {

        try {
            emitter.send(event);
        } catch (IOException | IllegalStateException e) {
            remove(memberId, emitter);
            log.debug("알림 SSE 전송 실패로 연결 목록에서 제거. memberId={}, reason={}", memberId, e.getMessage());
        }

    }

    void remove(Long memberId, SseEmitter emitter) {

        emitters.computeIfPresent(memberId, (id, connected) -> {
            connected.remove(emitter);
            return connected.isEmpty() ? null : connected;
        });

    }

}
