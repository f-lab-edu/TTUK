package com.ttuk.notification.live;

import com.ttuk.member.Member;
import com.ttuk.member.MemberRepository;
import com.ttuk.member.MemberRole;
import com.ttuk.support.TestcontainersConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.security.crypto.password.PasswordEncoder;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

// 로그인 확인·ASYNC 디스패치·오류 응답 형식은 공동구매 SSE 테스트에서 확인했으므로, 알림 연결이 새로 하는 일만 본다.
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfig.class)
class NotificationLiveStreamIntegrationTest {

    private static final String PASSWORD = "a123456789";

    @LocalServerPort
    int port;
    @Autowired
    MemberRepository memberRepository;
    @Autowired
    NotificationLiveEmitters emitters;
    @Autowired
    PasswordEncoder passwordEncoder;
    @Autowired
    JsonMapper jsonMapper;

    private final HttpClient client = HttpClient.newHttpClient();
    private Member buyer;
    private String buyerCookie;

    @BeforeEach
    void setUp() throws Exception {
        buyer = memberRepository.save(Member.builder()
                .email("buyer@ttuk.kr")
                .encodedPassword(passwordEncoder.encode(PASSWORD))
                .nickname("구매자")
                .role(MemberRole.BUYER)
                .phoneNum("01033334444")
                .zipCode("06236")
                .address("서울시 강남구 테헤란로 123")
                .build());
        buyerCookie = login("buyer@ttuk.kr");
    }

    @AfterEach
    void cleanUp() {
        memberRepository.deleteAll();
    }

    @Test
    @DisplayName("연결하면 200 text/event-stream이고, 첫 이벤트 connected에 내 회원 id가 오며, 이 서버의 연결 목록에 등록된다")
    void connect_sendsConnected() throws Exception {
        try (SseConnection connection = new SseConnection(client.send(streamRequest(), HttpResponse.BodyHandlers.ofLines()))) {
            assertThat(connection.response().statusCode()).isEqualTo(200);
            assertThat(connection.response().headers().firstValue("content-type").orElseThrow())
                    .startsWith("text/event-stream");

            Map<String, String> connected = connection.nextEvent();
            assertThat(connected.get("event")).isEqualTo(NotificationLiveService.CONNECTED_EVENT);
            assertThat(jsonMapper.readTree(connected.get("data")).get("memberId").asLong()).isEqualTo(buyer.getId());
            assertThat(emitters.connectionCount(buyer.getId())).isEqualTo(1);
        }
    }

    private HttpRequest streamRequest() {
        return HttpRequest.newBuilder(uri("/api/notifications/stream"))
                .header("Accept", "text/event-stream")
                .header("Cookie", buyerCookie)
                .GET()
                .build();
    }

    private String login(String email) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(uri("/api/auth/login"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("""
                        { "email": "%s", "password": "%s" }
                        """.formatted(email, PASSWORD)))
                .build();
        String setCookie = client.send(request, HttpResponse.BodyHandlers.ofString())
                .headers().firstValue("set-cookie").orElseThrow();
        return setCookie.substring(0, setCookie.indexOf(';'));
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    // 열린 SSE 응답을 다른 스레드에서 줄 단위로 읽어 큐에 넣고, 테스트는 이벤트 단위로 꺼낸다(공동구매 SSE 테스트와 같은 방식).
    private static final class SseConnection implements AutoCloseable {

        private final HttpResponse<Stream<String>> response;
        private final BlockingQueue<String> lines = new LinkedBlockingQueue<>();

        private SseConnection(HttpResponse<Stream<String>> response) {
            this.response = response;
            Thread.ofVirtual().start(() -> {
                try {
                    response.body().forEach(lines::add);
                } catch (RuntimeException ignored) {
                    // 테스트가 연결을 닫으면 읽기가 예외로 끝난다.
                }
            });
        }

        HttpResponse<Stream<String>> response() {
            return response;
        }

        // 빈 줄까지를 이벤트 하나로 모아 "필드 이름 → 값"으로 돌려준다. 주석 줄(:)은 건너뛴다.
        Map<String, String> nextEvent() throws InterruptedException {
            Map<String, String> fields = new HashMap<>();
            while (true) {
                String line = lines.poll(5, TimeUnit.SECONDS);
                if (line == null) {
                    throw new AssertionError("5초 안에 SSE 이벤트가 오지 않음");
                }
                if (line.isEmpty()) {
                    if (!fields.isEmpty()) {
                        return fields;
                    }
                    continue;
                }
                if (line.startsWith(":")) {
                    continue;
                }
                int colon = line.indexOf(':');
                fields.put(line.substring(0, colon), line.substring(colon + 1));
            }
        }

        @Override
        public void close() {
            response.body().close();
        }
    }

}