package com.ttuk.grouppurchase.live;

import com.ttuk.category.Category;
import com.ttuk.category.CategoryRepository;
import com.ttuk.grouppurchase.DiscountType;
import com.ttuk.grouppurchase.GroupPurchase;
import com.ttuk.grouppurchase.GroupPurchaseRepository;
import com.ttuk.grouppurchase.event.GroupPurchaseCreatedEvent;
import com.ttuk.grouppurchase.redis.GroupPurchaseRedisRepository;
import com.ttuk.member.Member;
import com.ttuk.member.MemberRepository;
import com.ttuk.member.MemberRole;
import com.ttuk.participation.ParticipationRepository;
import com.ttuk.participation.ParticipationService;
import com.ttuk.support.TestcontainersConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfig.class)
class GroupPurchaseLiveStreamIntegrationTest {

    private static final String PASSWORD = "a123456789";
    private static final long FRESH_FOOD_ID = 1L;

    @LocalServerPort
    int port;
    @Autowired
    MemberRepository memberRepository;
    @Autowired
    CategoryRepository categoryRepository;
    @Autowired
    GroupPurchaseRepository groupPurchaseRepository;
    @Autowired
    ParticipationRepository participationRepository;
    @Autowired
    ParticipationService participationService;
    @Autowired
    GroupPurchaseRedisRepository groupPurchaseRedisRepository;
    @Autowired
    StringRedisTemplate redisTemplate;
    @Autowired
    PasswordEncoder passwordEncoder;
    @Autowired
    JsonMapper jsonMapper;
    @Autowired
    Clock clock;

    private final HttpClient client = HttpClient.newHttpClient();
    private Member seller;
    private Member buyer;
    private String buyerCookie;

    @BeforeEach
    void setUp() throws Exception {
        seller = memberRepository.save(member("seller@ttuk.kr", "진도농장", MemberRole.SELLER, "01011112222"));
        buyer = memberRepository.save(member("buyer@ttuk.kr", "구매자", MemberRole.BUYER, "01033334444"));
        buyerCookie = login("buyer@ttuk.kr");
    }

    @AfterEach
    void cleanUp() {
        redisTemplate.delete(redisTemplate.keys("group_purchase:*"));
        participationRepository.deleteAll();
        groupPurchaseRepository.deleteAll();
        memberRepository.deleteAll();
    }

    @Test
    @DisplayName("연결하면 200 text/event-stream이고, 바로 지금 인원·단가를 snapshot으로 보낸다")
    void connect_sendsSnapshot() throws Exception {
        Long id = openGroupPurchase();
        participationService.join(id, buyer.getId(), 1);

        try (SseConnection connection = connect(id)) {
            assertThat(connection.response().statusCode()).isEqualTo(200);
            assertThat(connection.response().headers().firstValue("content-type").orElseThrow())
                    .startsWith("text/event-stream");

            Map<String, String> snapshot = connection.nextEvent();
            JsonNode data = jsonMapper.readTree(snapshot.get("data"));
            assertThat(snapshot.get("event")).isEqualTo("snapshot");
            assertThat(Long.parseLong(snapshot.get("id"))).isEqualTo(data.get("version").asLong());
            assertThat(data.get("status").asString()).isEqualTo("OPEN");
            assertThat(data.get("currentHeadcount").asInt()).isEqualTo(1);
            assertThat(data.get("currentPrice").asInt()).isEqualTo(3000);
        }
    }

    @Test
    @DisplayName("연결한 뒤 누가 참여하면 같은 연결로 update가 오고, version은 snapshot보다 크다")
    void join_sendsUpdate() throws Exception {
        Long id = openGroupPurchase();
        Member other = memberRepository.save(member("other@ttuk.kr", "다른구매자", MemberRole.BUYER, "01055556666"));

        try (SseConnection connection = connect(id)) {
            Map<String, String> snapshot = connection.nextEvent();

            participationService.join(id, other.getId(), 1);

            Map<String, String> update = connection.nextEvent();
            JsonNode data = jsonMapper.readTree(update.get("data"));
            assertThat(update.get("event")).isEqualTo("update");
            assertThat(data.get("eventType").asString()).isEqualTo("JOINED");
            assertThat(data.get("currentHeadcount").asInt()).isEqualTo(1);
            assertThat(Long.parseLong(update.get("id"))).isGreaterThan(Long.parseLong(snapshot.get("id")));
        }
    }

    @Test
    @DisplayName("Redis에 공동구매 키가 없으면 상세 조회와 같은 DB 값(0명·기본가)으로 snapshot을 보내고 version은 0이다")
    void connect_withoutRedis_snapshotFromDb() throws Exception {
        Long id = saveGroupPurchase(LocalDateTime.now(clock).plusDays(3)).getId();

        try (SseConnection connection = connect(id)) {
            Map<String, String> snapshot = connection.nextEvent();
            JsonNode data = jsonMapper.readTree(snapshot.get("data"));
            assertThat(snapshot.get("id")).isEqualTo("0");
            assertThat(data.get("status").asString()).isEqualTo("OPEN");
            assertThat(data.get("currentHeadcount").asInt()).isZero();
            assertThat(data.get("currentPrice").asInt()).isEqualTo(3000);
        }
    }

    @Test
    @DisplayName("마감 시각이 지난 공동구매는 연결하지 않고 204로 응답한다")
    void finished_noContent() throws Exception {
        Long id = saveGroupPurchase(LocalDateTime.now(clock).minusHours(1)).getId();

        HttpResponse<String> response = client.send(streamRequest(id, buyerCookie), HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(204);
        assertThat(response.body()).isEmpty();
    }

    @Test
    @DisplayName("없는 공동구매는 Accept가 text/event-stream이어도 404 JSON으로 응답한다")
    void notFound_json() throws Exception {
        HttpResponse<String> response = client.send(streamRequest(999_999L, buyerCookie), HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(404);
        assertThat(response.headers().firstValue("content-type").orElseThrow()).startsWith("application/json");
        assertThat(response.body()).contains("GROUP_PURCHASE_NOT_FOUND");
    }

    @Test
    @DisplayName("로그인하지 않으면 Accept가 text/event-stream이어도 401 JSON으로 응답한다")
    void unauthorized_json() throws Exception {
        Long id = openGroupPurchase();

        HttpResponse<String> response = client.send(streamRequest(id, null), HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(response.headers().firstValue("content-type").orElseThrow()).startsWith("application/json");
        assertThat(response.body()).contains("UNAUTHORIZED");
    }

    private SseConnection connect(Long groupPurchaseId) throws Exception {
        return new SseConnection(client.send(streamRequest(groupPurchaseId, buyerCookie), HttpResponse.BodyHandlers.ofLines()));
    }

    private HttpRequest streamRequest(Long groupPurchaseId, String cookie) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri("/api/group-purchases/" + groupPurchaseId + "/stream"))
                .header("Accept", "text/event-stream")
                .GET();
        if (cookie != null) {
            builder.header("Cookie", cookie);
        }
        return builder.build();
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

    private Long openGroupPurchase() {
        GroupPurchase groupPurchase = saveGroupPurchase(LocalDateTime.now(clock).plusDays(3));
        groupPurchaseRedisRepository.initialize(GroupPurchaseCreatedEvent.from(groupPurchase));
        return groupPurchase.getId();
    }

    private GroupPurchase saveGroupPurchase(LocalDateTime closeAt) {
        Category category = categoryRepository.findById(FRESH_FOOD_ID).orElseThrow();
        return groupPurchaseRepository.save(GroupPurchase.builder()
                .seller(seller)
                .category(category)
                .title("대파 한 단")
                .description("진도 대파, 11/12 수확")
                .unit("단")
                .basePrice(3000)
                .floorPrice(2500)
                .discountType(DiscountType.RATE)
                .discountValue(5)
                .discountStepSize(10)
                .maxHeadcount(50)
                .closeAt(closeAt.withNano(0))
                .build());
    }

    private Member member(String email, String nickname, MemberRole role, String phoneNum) {
        return Member.builder()
                .email(email)
                .encodedPassword(passwordEncoder.encode(PASSWORD))
                .nickname(nickname)
                .role(role)
                .phoneNum(phoneNum)
                .zipCode("06236")
                .address("서울시 강남구 테헤란로 123")
                .build();
    }

    // 열린 SSE 응답을 다른 스레드에서 줄 단위로 읽어 큐에 넣고, 테스트는 이벤트 단위로 꺼낸다.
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