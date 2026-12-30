package com.ttuk.notification.live;

import com.ttuk.global.sse.SseHeartbeatTarget;
import com.ttuk.global.sse.SseShutdownTarget;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArraySet;

// 이 서버에 열린 알림 SSE 연결을 회원별로 들고 있다. 탭을 여러 개 열면 한 회원에 연결이 여러 개다.
// 한 회원의 연결은 MAX_CONNECTIONS_PER_MEMBER개까지다. 넘으면 가장 오래된 연결을 끊는다.
// 공동구매 실시간 방송(GroupPurchaseLiveEmitters)과 같은 방식이고, 키만 회원 id다.
@Slf4j
@Component
public class NotificationLiveEmitters implements SseHeartbeatTarget, SseShutdownTarget {

    public static final String NOTIFICATION_EVENT = "notification";
    private static final String HEARTBEAT_COMMENT = "keep-alive";
    static final int MAX_CONNECTIONS_PER_MEMBER = 5;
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
    // 연결은 들어온 순서대로 보관한다(CopyOnWriteArraySet). 그래서 맨 앞이 가장 오래된 연결이다.
    // 한 회원에 5개면 충분하다(탭 여러 개는 정상). 넘는 건 정리되지 않은 탭이거나 연결을 계속 여는 클라이언트다.
    public void add(Long memberId, SseEmitter emitter) {
        List<SseEmitter> evicted = new ArrayList<>();
        emitters.compute(memberId, (id, connected) -> {
            Set<SseEmitter> result = connected == null ? new CopyOnWriteArraySet<>() : connected;
            result.add(emitter);
            while (result.size() > MAX_CONNECTIONS_PER_MEMBER) {
                SseEmitter oldest = result.iterator().next();
                result.remove(oldest);
                evicted.add(oldest);
            }
            return result;
        });
        // 끊기는 compute 밖에서 한다. complete가 부르는 완료 콜백(remove)이 같은 키를 다시 고치기 때문이다.
        for (SseEmitter oldest : evicted) {
            closeOldest(memberId, oldest);
        }
        emitter.onCompletion(() -> remove(memberId, emitter));
        emitter.onTimeout(emitter::complete);
        emitter.onError(e -> remove(memberId, emitter));
    }

    @Override
    public void sendHeartbeat() {
        emitters.forEach((memberId, connected) -> {
            for (SseEmitter emitter : connected) {
                trySend(memberId, emitter, SseEmitter.event().comment(HEARTBEAT_COMMENT));
            }
        });
    }

    // 서버가 내려가기 시작할 때 SseShutdown이 부른다. 열린 연결을 서버가 먼저 정상 종료한다.
    // 목록에서 빼는 일은 complete 뒤에 불리는 완료 콜백(remove)이 한다.
    @Override
    public void closeAll() {
        emitters.forEach((memberId, connected) -> {
            for (SseEmitter emitter : connected) {
                try {
                    emitter.complete();
                } catch (RuntimeException e) {
                    log.debug("종료 중 알림 연결 닫기 실패. memberId={}, reason={}", memberId, e.getMessage());
                }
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

    private void closeOldest(Long memberId, SseEmitter oldest) {

        try {
            oldest.complete();
            log.info("회원당 알림 연결 수 초과로 가장 오래된 연결 종료. memberId={}", memberId);
        } catch (RuntimeException e) {
            log.debug("가장 오래된 알림 연결 종료 실패(이미 끝난 연결). memberId={}, reason={}", memberId, e.getMessage());
        }

    }

    void remove(Long memberId, SseEmitter emitter) {

        emitters.computeIfPresent(memberId, (id, connected) -> {
            connected.remove(emitter);
            return connected.isEmpty() ? null : connected;
        });

    }

}