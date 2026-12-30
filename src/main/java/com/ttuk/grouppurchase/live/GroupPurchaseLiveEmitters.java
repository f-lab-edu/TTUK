package com.ttuk.grouppurchase.live;

import com.ttuk.global.sse.SseHeartbeatTarget;
import com.ttuk.global.sse.SseShutdownTarget;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter.SseEventBuilder;


@Slf4j
@Component
public class GroupPurchaseLiveEmitters implements SseHeartbeatTarget, SseShutdownTarget {

    public static final String UPDATE_EVENT = "update";
    private static final String HEARTBEAT_COMMENT = "keep-alive";

    private final Map<Long, Set<SseEmitter>> emitters = new ConcurrentHashMap<>();

    // 완료·타임아웃·오류 콜백은 여기서만 등록한다. 다른 곳에서 콜백을 더 달지 않는다.
    public void add(Long groupPurchaseId, SseEmitter emitter) {

        emitters.compute(groupPurchaseId, (id, connected) -> {
            Set<SseEmitter> result = connected == null ? ConcurrentHashMap.newKeySet() : connected;
            result.add(emitter);
            return result;
        });
        emitter.onCompletion(() -> remove(groupPurchaseId, emitter));
        emitter.onTimeout(emitter::complete);
        emitter.onError(e -> remove(groupPurchaseId, emitter));

    }

    public void sendUpdate(Long groupPurchaseId, long version, String data){

        Set<SseEmitter> connected = emitters.get(groupPurchaseId);
        if(connected == null){
            return;
        }
        for(SseEmitter emitter : connected){
            trySend(groupPurchaseId, emitter, SseEmitter.event().name(UPDATE_EVENT).id(String.valueOf(version)).data(data));
        }

    }

    @Override
    public void sendHeartbeat(){

        emitters.forEach((groupPurchaseId, connected) -> {
            for(SseEmitter emitter : connected) {
                trySend(groupPurchaseId, emitter, SseEmitter.event().comment(HEARTBEAT_COMMENT));
            }
        });

    }

    // 서버가 내려가기 시작할 때 SseShutdown이 부른다. 열린 연결을 서버가 먼저 정상 종료한다.
    // 목록에서 빼는 일은 complete 뒤에 불리는 완료 콜백(remove)이 한다.
    @Override
    public void closeAll() {

        emitters.forEach((groupPurchaseId, connected) -> {

            for(SseEmitter emitter : connected) {
                try {
                    emitter.complete();
                } catch (RuntimeException e) {
                    log.debug("종료 중 실시간 연결 닫기 실패. groupPurchaseId={}, reason={}", groupPurchaseId, e.getMessage());
                }
            }

        });

    }

    public int connectionCount(Long groupPurchaseId) {

        Set<SseEmitter> connected = emitters.get(groupPurchaseId);
        return connected == null ? 0 : connected.size();

    }

    // 보내다 IOException이 나면(화면이 떠남) 목록에서만 뺀다. 연결 마무리는 서블릿 컨테이너의 오류 알림을 받은 Spring MVC가 하므로 complete·completeWithError를 부르지 않는다.
    // IllegalStateException은 이미 끝난 연결에 보냈거나 쓰기 중 다른 오류가 난 경우다.
    private void trySend(Long groupPurchaseId, SseEmitter emitter, SseEventBuilder event) {
            try {
                emitter.send(event);
            } catch (IOException | IllegalStateException e){
                remove(groupPurchaseId, emitter);
                log.debug("실시간 전송 실패로 연결 목록에서 제거. groupPurchaseId={}, reason={}", groupPurchaseId, e.getMessage());
            }
    }

    void remove(Long groupPurchaseId, SseEmitter emitter){
        emitters.computeIfPresent(groupPurchaseId, (id, connected) -> {
           connected.remove(emitter);
           return connected.isEmpty() ? null : connected;
        });
    }


}
