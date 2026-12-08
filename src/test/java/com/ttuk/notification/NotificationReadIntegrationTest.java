package com.ttuk.notification;

import com.ttuk.category.CategoryRepository;
import com.ttuk.grouppurchase.DiscountType;
import com.ttuk.grouppurchase.GroupPurchase;
import com.ttuk.grouppurchase.GroupPurchaseRepository;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfig.class)
class NotificationReadIntegrationTest {

    private static final String URL = "/api/notifications";
    private static final String BUYER_EMAIL = "buyer@ttuk.kr";
    private static final String OTHER_EMAIL = "other@ttuk.kr";
    private static final String PASSWORD = "a123456789";
    private static final long FRESH_FOOD_ID = 1L;
    private static final String INSERT_NOTIFICATION = """
            insert into notification (outbox_id, member_id, group_purchase_id, type, message, is_read, created_at, read_at)
            values (?, ?, ?, ?, ?, ?, ?, ?)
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
    @DisplayName("안 읽은 알림은 읽음으로 바뀌고, 이미 읽은 알림은 처음 읽은 시각을 그대로 둔다")
    void read() throws Exception {
        Long unread = save(buyer, null);
        LocalDateTime firstReadAt = now.minusDays(1);
        Long alreadyRead = save(buyer, firstReadAt);
        Cookie cookie = login(BUYER_EMAIL);

        mockMvc.perform(patch(URL + "/{notificationId}/read", unread).cookie(cookie))
                .andExpect(status().isNoContent());
        mockMvc.perform(patch(URL + "/{notificationId}/read", alreadyRead).cookie(cookie))
                .andExpect(status().isNoContent());

        assertThat(isRead(unread)).isTrue();
        assertThat(readAt(unread)).isAfter(firstReadAt);
        assertThat(readAt(alreadyRead)).isEqualTo(firstReadAt);
    }

    @Test
    @DisplayName("남의 알림이면 403 NOT_NOTIFICATION_OWNER로 바꾸지 않고, 없는 알림이면 404 NOTIFICATION_NOT_FOUND")
    void read_notOwnerOrNotFound() throws Exception {
        Long othersNotification = save(other, null);
        Cookie cookie = login(BUYER_EMAIL);

        mockMvc.perform(patch(URL + "/{notificationId}/read", othersNotification).cookie(cookie))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("NOT_NOTIFICATION_OWNER"));
        mockMvc.perform(patch(URL + "/{notificationId}/read", othersNotification + 1000).cookie(cookie))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("NOTIFICATION_NOT_FOUND"));

        assertThat(isRead(othersNotification)).isFalse();
    }

    @Test
    @DisplayName("전체 읽음은 내 안 읽은 알림만 읽음으로 바꾸고, 이미 읽은 알림의 시각과 남의 알림은 그대로 둔다")
    void readAll() throws Exception {
        Long firstUnread = save(buyer, null);
        Long secondUnread = save(buyer, null);
        LocalDateTime firstReadAt = now.minusDays(1);
        Long alreadyRead = save(buyer, firstReadAt);
        Long othersUnread = save(other, null);

        mockMvc.perform(patch(URL + "/read-all").cookie(login(BUYER_EMAIL)))
                .andExpect(status().isNoContent());

        assertThat(isRead(firstUnread)).isTrue();
        assertThat(isRead(secondUnread)).isTrue();
        assertThat(readAt(firstUnread)).isAfter(firstReadAt);
        assertThat(readAt(alreadyRead)).isEqualTo(firstReadAt);
        assertThat(isRead(othersUnread)).isFalse();
    }

    // 알림 하나에 아웃박스 하나. (outbox_id, member_id) UNIQUE라 같은 회원의 알림은 아웃박스가 달라야 한다.
    // 읽음 여부·읽은 시각을 알림마다 정하려고 워커(NotificationWriter)와 같은 컬럼으로 직접 넣는다. readAt이 null이면 안 읽음.
    private Long save(Member member, LocalDateTime readAt) {
        NotificationOutbox outbox = outboxRepository.save(NotificationOutbox.builder()
                .groupPurchase(groupPurchase)
                .type(NotificationType.NEW_GROUP_PURCHASE)
                .payload("{}")
                .build());

        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcClient.sql(INSERT_NOTIFICATION)
                .params(outbox.getId(), member.getId(), groupPurchase.getId(),
                        NotificationType.NEW_GROUP_PURCHASE.name(), "구독한 신선식품 카테고리에 '대파 한 단' 공동구매가 열렸어요",
                        readAt != null, now, readAt)
                .update(keyHolder);
        return keyHolder.getKey().longValue();
    }

    // 응답이 204라 본문이 없으므로, 바뀐 결과는 DB에서 직접 읽는다(is_read가 TINYINT 0/1로 저장되는지도 함께 확인).
    private boolean isRead(Long notificationId) {
        return jdbcClient.sql("select is_read from notification where id = ?")
                .param(notificationId)
                .query(Boolean.class)
                .single();
    }

    private LocalDateTime readAt(Long notificationId) {
        return jdbcClient.sql("select read_at from notification where id = ?")
                .param(notificationId)
                .query(LocalDateTime.class)
                .single();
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