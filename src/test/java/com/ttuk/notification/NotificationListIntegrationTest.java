package com.ttuk.notification;

import com.ttuk.grouppurchase.DiscountType;
import com.ttuk.grouppurchase.GroupPurchase;
import com.ttuk.grouppurchase.GroupPurchaseRepository;
import com.ttuk.category.CategoryRepository;
import com.ttuk.member.Member;
import com.ttuk.member.MemberRepository;
import com.ttuk.member.MemberRole;
import com.ttuk.support.TestcontainersConfig;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfig.class)
class NotificationListIntegrationTest {

    private static final String URL = "/api/notifications";
    private static final String BUYER_EMAIL = "buyer@ttuk.kr";
    private static final String OTHER_EMAIL = "other@ttuk.kr";
    private static final String PASSWORD = "a123456789";
    private static final long FRESH_FOOD_ID = 1L;
    private static final String INSERT_NOTIFICATION = """
            insert into notification (outbox_id, member_id, group_purchase_id, type, message, is_read, created_at)
            values (?, ?, ?, ?, ?, ?, ?)
            """;

    @Autowired
    MockMvc mockMvc;
    @Autowired
    MemberRepository memberRepository;
    @Autowired
    CategoryRepository categoryRepository;
    @Autowired
    GroupPurchaseRepository groupPurchaseRepository;
    @Autowired
    NotificationOutboxRepository outboxRepository;
    @Autowired
    NotificationRepository notificationRepository;
    @Autowired
    PasswordEncoder passwordEncoder;
    @Autowired
    JdbcClient jdbcClient;
    @Autowired
    Clock clock;

    private Member buyer;
    private Member other;
    private GroupPurchase groupPurchase;
    private LocalDateTime now;

    @BeforeEach
    void setUp() {
        now = LocalDateTime.now(clock).withNano(0);
        Member seller = saveMember("seller@ttuk.kr", "진도농장", MemberRole.SELLER, "01022223333");
        buyer = saveMember(BUYER_EMAIL, "구매자", MemberRole.BUYER, "01011110001");
        other = saveMember(OTHER_EMAIL, "다른구매자", MemberRole.BUYER, "01011110002");
        groupPurchase = groupPurchaseRepository.save(GroupPurchase.builder()
                .seller(seller)
                .category(categoryRepository.getReferenceById(FRESH_FOOD_ID))
                .title("대파 한 단")
                .unit("단")
                .basePrice(3000)
                .floorPrice(2500)
                .discountType(DiscountType.RATE)
                .discountValue(5)
                .discountStepSize(10)
                .maxHeadcount(50)
                .closeAt(now.plusDays(3))
                .build());
    }

    // 알림 → 아웃박스 → 공동구매 → 회원 순서로, 가리키는 쪽부터 지운다.
    @AfterEach
    void cleanUp() {
        notificationRepository.deleteAllInBatch();
        outboxRepository.deleteAllInBatch();
        groupPurchaseRepository.deleteAll();
        memberRepository.deleteAllInBatch();
    }

    @Test
    @DisplayName("내 알림만 최신순으로 나오고, 마지막 알림 id를 cursor로 보내면 그 이전 알림이 이어서 나온다")
    void list_cursor() throws Exception {
        Long first = save(buyer, "첫 번째 알림", false, now.minusMinutes(2));
        Long second = save(buyer, "두 번째 알림", true, now.minusMinutes(1));
        Long third = save(buyer, "세 번째 알림", false, now);
        save(other, "남의 알림", false, now);
        Cookie cookie = login(BUYER_EMAIL);

        mockMvc.perform(get(URL)
                        .param("size", "2")
                        .cookie(cookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.unreadCount").value(2))
                .andExpect(jsonPath("$.data.content.length()").value(2))
                .andExpect(jsonPath("$.data.content[0].notificationId").value(third))
                .andExpect(jsonPath("$.data.content[0].type").value("NEW_GROUP_PURCHASE"))
                .andExpect(jsonPath("$.data.content[0].groupPurchaseId").value(groupPurchase.getId()))
                .andExpect(jsonPath("$.data.content[0].message").value("세 번째 알림"))
                .andExpect(jsonPath("$.data.content[0].read").value(false))
                .andExpect(jsonPath("$.data.content[0].createdAt").value(iso(now)))
                .andExpect(jsonPath("$.data.content[1].notificationId").value(second))
                .andExpect(jsonPath("$.data.content[1].read").value(true))
                .andExpect(jsonPath("$.data.hasNext").value(true))
                .andExpect(jsonPath("$.data.nextCursor").value(second));

        mockMvc.perform(get(URL)
                        .param("size", "2")
                        .param("cursor", String.valueOf(second))
                        .cookie(cookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.unreadCount").value(2))
                .andExpect(jsonPath("$.data.content.length()").value(1))
                .andExpect(jsonPath("$.data.content[0].notificationId").value(first))
                .andExpect(jsonPath("$.data.hasNext").value(false))
                .andExpect(jsonPath("$.data.nextCursor").value(nullValue()));
    }

    @Test
    @DisplayName("unreadOnly=true면 안 읽은 알림만 최신순으로 나온다")
    void list_unreadOnly() throws Exception {
        Long first = save(buyer, "첫 번째 알림", false, now.minusMinutes(2));
        save(buyer, "두 번째 알림", true, now.minusMinutes(1));
        Long third = save(buyer, "세 번째 알림", false, now);

        mockMvc.perform(get(URL)
                        .param("unreadOnly", "true")
                        .cookie(login(BUYER_EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.unreadCount").value(2))
                .andExpect(jsonPath("$.data.content.length()").value(2))
                .andExpect(jsonPath("$.data.content[0].notificationId").value(third))
                .andExpect(jsonPath("$.data.content[1].notificationId").value(first))
                .andExpect(jsonPath("$.data.hasNext").value(false));
    }

    // 알림 하나에 아웃박스 하나. (outbox_id, member_id) UNIQUE라 같은 회원의 알림은 아웃박스가 달라야 한다.
    // created_at·is_read를 알림마다 정하려고 워커(NotificationWriter)와 같은 컬럼으로 직접 넣는다.
    private Long save(Member member, String message, boolean read, LocalDateTime createdAt) {
        NotificationOutbox outbox = outboxRepository.save(NotificationOutbox.builder()
                .groupPurchase(groupPurchase)
                .type(NotificationType.NEW_GROUP_PURCHASE)
                .payload("{}")
                .build());

        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcClient.sql(INSERT_NOTIFICATION)
                .params(outbox.getId(), member.getId(), groupPurchase.getId(),
                        NotificationType.NEW_GROUP_PURCHASE.name(), message, read, createdAt)
                .update(keyHolder);
        return keyHolder.getKey().longValue();
    }

    private String iso(LocalDateTime time) {
        return time.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
    }

    private Member saveMember(String email, String nickname, MemberRole role, String phoneNum) {
        return memberRepository.save(Member.builder()
                .email(email)
                .encodedPassword(passwordEncoder.encode(PASSWORD))
                .nickname(nickname)
                .role(role)
                .phoneNum(phoneNum)
                .zipCode("06236")
                .address("서울시 강남구 테헤란로 123")
                .build());
    }

    private Cookie login(String email) throws Exception {
        String json = """
                { "email": "%s", "password": "%s" }
                """.formatted(email, PASSWORD);
        return mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json))
                .andReturn().getResponse().getCookie("SESSION");
    }

}