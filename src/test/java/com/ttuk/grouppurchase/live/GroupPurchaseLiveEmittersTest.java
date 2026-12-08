package com.ttuk.grouppurchase.live;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;

class GroupPurchaseLiveEmittersTest {

    private static final long VERSION = 1764208800124L;
    private static final String PAYLOAD =
            "{\"groupPurchaseId\":7,\"version\":1764208800124,\"currentHeadcount\":13,\"currentPrice\":2850}";

    private final GroupPurchaseLiveEmitters emitters = new GroupPurchaseLiveEmitters();

    @Test
    @DisplayName("update는 그 공동구매에 등록된 연결에만 event·id·data로 보낸다")
    void sendUpdate() {
        RecordingSseEmitter cheolsu = new RecordingSseEmitter();
        RecordingSseEmitter younghee = new RecordingSseEmitter();
        RecordingSseEmitter minji = new RecordingSseEmitter();
        emitters.add(7L, cheolsu);
        emitters.add(7L, younghee);
        emitters.add(12L, minji);

        emitters.sendUpdate(7L, VERSION, PAYLOAD);

        assertThat(emitters.connectionCount(7L)).isEqualTo(2);
        assertThat(cheolsu.sent).singleElement().asString()
                .contains("event:update\n", "id:" + VERSION + "\n", PAYLOAD);
        assertThat(younghee.sent).singleElement().asString()
                .contains("event:update\n", "id:" + VERSION + "\n", PAYLOAD);
        assertThat(minji.sent).isEmpty();
    }

    @Test
    @DisplayName("주석 줄은 공동구매와 상관없이 모든 연결에 보낸다")
    void sendHeartbeat() {
        RecordingSseEmitter cheolsu = new RecordingSseEmitter();
        RecordingSseEmitter minji = new RecordingSseEmitter();
        emitters.add(7L, cheolsu);
        emitters.add(12L, minji);

        emitters.sendHeartbeat();

        assertThat(cheolsu.sent).singleElement().asString().startsWith(":").contains("keep-alive");
        assertThat(minji.sent).singleElement().asString().startsWith(":").contains("keep-alive");
    }

    @Test
    @DisplayName("보내다 IOException이 난 연결은 목록에서 빠지고, 다른 연결은 계속 받는다")
    void sendFailure_removesOnlyFailedConnection() {
        RecordingSseEmitter cheolsu = new RecordingSseEmitter();
        RecordingSseEmitter younghee = new RecordingSseEmitter();
        younghee.failOnSend = true;
        emitters.add(7L, cheolsu);
        emitters.add(7L, younghee);

        emitters.sendUpdate(7L, VERSION, PAYLOAD);
        emitters.sendUpdate(7L, VERSION + 1, PAYLOAD);

        assertThat(emitters.connectionCount(7L)).isEqualTo(1);
        assertThat(cheolsu.sent).hasSize(2);
        assertThat(younghee.completed).isFalse();
    }

    @Test
    @DisplayName("연결이 끝나면(완료 콜백) 목록에서 빠지고, 마지막 연결이면 그 공동구매 칸도 지워진다")
    void completion_removesConnection() {
        RecordingSseEmitter cheolsu = new RecordingSseEmitter();
        emitters.add(7L, cheolsu);

        cheolsu.completionCallback.run();
        emitters.sendUpdate(7L, VERSION, PAYLOAD);

        assertThat(emitters.connectionCount(7L)).isZero();
        assertThat(cheolsu.sent).isEmpty();
    }

    @Test
    @DisplayName("오류 콜백이 불리면 그 연결만 목록에서 빠진다")
    void error_removesConnection() {
        RecordingSseEmitter cheolsu = new RecordingSseEmitter();
        RecordingSseEmitter younghee = new RecordingSseEmitter();
        emitters.add(7L, cheolsu);
        emitters.add(7L, younghee);

        younghee.errorCallback.accept(new IOException("Broken pipe"));

        assertThat(emitters.connectionCount(7L)).isEqualTo(1);
    }

    @Test
    @DisplayName("타임아웃이 나면 연결을 정상 종료(complete)한다")
    void timeout_completes() {
        RecordingSseEmitter cheolsu = new RecordingSseEmitter();
        emitters.add(7L, cheolsu);

        cheolsu.timeoutCallback.run();

        assertThat(cheolsu.completed).isTrue();
    }
}