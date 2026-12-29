package com.ttuk.grouppurchase;

import com.ttuk.category.Category;
import com.ttuk.category.CategoryRepository;
import com.ttuk.grouppurchase.redis.GroupPurchaseRedisKeys;
import com.ttuk.member.Member;
import com.ttuk.member.MemberRepository;
import com.ttuk.member.MemberRole;
import com.ttuk.participation.Participation;
import com.ttuk.participation.ParticipationRepository;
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
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfig.class)
class GroupPurchaseDetailLiveIntegrationTest {

    private static final String SELLER_EMAIL = "seller@ttuk.kr";
    private static final String BUYER_EMAIL = "buyer@ttuk.kr";
    private static final String PASSWORD = "a123456789";
    private static final long FRESH_FOOD_ID = 1L;

    @Autowired
    MockMvc mockMvc;
    @Autowired
    MemberRepository memberRepository;
    @Autowired
    CategoryRepository categoryRepository;
    @Autowired
    GroupPurchaseRepository groupPurchaseRepository;
    @Autowired
    StringRedisTemplate redisTemplate;
    @Autowired
    PasswordEncoder passwordEncoder;
    @Autowired
    Clock clock;
    @Autowired
    JdbcTemplate jdbcTemplate;
    @Autowired
    ParticipationRepository participationRepository;


    private Member seller;
    private Member buyer;
    private Cookie buyerCookie;
    private List<String> redisKeys = List.of();

    @BeforeEach
    void setUp() throws Exception {
        seller = memberRepository.save(member(SELLER_EMAIL, "진도농장", MemberRole.SELLER, "01011112222"));
        buyer = memberRepository.save(member(BUYER_EMAIL, "구매자", MemberRole.BUYER, "01033334444"));
        buyerCookie = loginAndGetCookie(BUYER_EMAIL);
    }

    @AfterEach
    void cleanUp() {
        redisTemplate.delete(redisKeys);
        participationRepository.deleteAll();
        groupPurchaseRepository.deleteAll();
        memberRepository.deleteAll();
    }

    @Test
    @DisplayName("Redis 값이 있으면 현재 인원·단가·상태를 Redis에서 읽고, 참여한 회원은 joined가 true다")
    void detail_withLiveValues() throws Exception {
        GroupPurchase groupPurchase = saveGroupPurchase();
        Long id = groupPurchase.getId();

        redisTemplate.opsForValue().set(GroupPurchaseRedisKeys.headcount(id), "12");
        redisTemplate.opsForValue().set(GroupPurchaseRedisKeys.price(id), "2850");
        redisTemplate.opsForValue().set(GroupPurchaseRedisKeys.status(id), "CLOSED");
        redisTemplate.opsForSet().add(GroupPurchaseRedisKeys.participants(id), String.valueOf(buyer.getId()));
        redisKeys = List.of(
                GroupPurchaseRedisKeys.headcount(id),
                GroupPurchaseRedisKeys.price(id),
                GroupPurchaseRedisKeys.status(id),
                GroupPurchaseRedisKeys.participants(id));

        mockMvc.perform(get("/api/group-purchases/{id}", id).cookie(buyerCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.currentHeadcount").value(12))
                .andExpect(jsonPath("$.data.currentPrice").value(2850))
                .andExpect(jsonPath("$.data.status").value("CLOSED"))
                .andExpect(jsonPath("$.data.joined").value(true));
    }

    @Test
    @DisplayName("Redis 키가 없으면 DB의 JOINED 인원과 그 인원의 단가로 내려가고, 참여하지 않은 회원은 joined가 false다")
    void detail_withoutLiveValues() throws Exception {
        GroupPurchase groupPurchase = saveGroupPurchase();

        mockMvc.perform(get("/api/group-purchases/{id}", groupPurchase.getId()).cookie(buyerCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.currentHeadcount").value(0))
                .andExpect(jsonPath("$.data.currentPrice").value(3000))
                .andExpect(jsonPath("$.data.status").value("OPEN"))
                .andExpect(jsonPath("$.data.joined").value(false));
    }

    @Test
    @DisplayName("상태가 OPEN이어도 마감 시각이 지났으면 CLOSED로 내려간다")
    void detail_closedByTime() throws Exception {
        GroupPurchase groupPurchase = saveGroupPurchase();
        jdbcTemplate.update("UPDATE group_purchase SET close_at = ? WHERE id = ?",
                LocalDateTime.now(clock).minusMinutes(1), groupPurchase.getId());

        mockMvc.perform(get("/api/group-purchases/{id}", groupPurchase.getId()).cookie(buyerCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CLOSED"));
    }

    @Test
    @DisplayName("정산이 멈춰 DB가 OPEN인 채 마감이 지나고 Redis 키도 없으면, DB의 JOINED 인원·그 인원의 단가·참여 여부로 내려간다")
    void detail_unsettled_afterRedisExpired() throws Exception {
        GroupPurchase groupPurchase = saveGroupPurchase();
        saveJoined(groupPurchase, buyer);
        jdbcTemplate.update("UPDATE group_purchase SET close_at = ? WHERE id = ?",
                LocalDateTime.now(clock).minusDays(2), groupPurchase.getId());

        mockMvc.perform(get("/api/group-purchases/{id}", groupPurchase.getId()).cookie(buyerCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.currentHeadcount").value(1))
                .andExpect(jsonPath("$.data.currentPrice").value(3000))
                .andExpect(jsonPath("$.data.status").value("CLOSED"))
                .andExpect(jsonPath("$.data.nextDiscountIn").value(nullValue()))
                .andExpect(jsonPath("$.data.joined").value(true));
    }

    @Test
    @DisplayName("Redis 상태를 모르거나 인원이 숫자가 아니면 DB 상태와 DB의 JOINED 인원·그 인원의 단가로 내려간다")
    void detail_invalidLiveValues() throws Exception {
        GroupPurchase groupPurchase = saveGroupPurchase();
        Long id = groupPurchase.getId();

        redisTemplate.opsForValue().set(GroupPurchaseRedisKeys.headcount(id), "abc");
        redisTemplate.opsForValue().set(GroupPurchaseRedisKeys.price(id), "2850");
        redisTemplate.opsForValue().set(GroupPurchaseRedisKeys.status(id), "PAUSED");
        redisKeys = List.of(
                GroupPurchaseRedisKeys.headcount(id),
                GroupPurchaseRedisKeys.price(id),
                GroupPurchaseRedisKeys.status(id));

        mockMvc.perform(get("/api/group-purchases/{id}", id).cookie(buyerCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.currentHeadcount").value(0))
                .andExpect(jsonPath("$.data.currentPrice").value(3000))
                .andExpect(jsonPath("$.data.status").value("OPEN"));
    }

    @Test
    @DisplayName("정산으로 끝나고 Redis 키가 사라진 뒤에도 DB의 최종 인원·단가로 내려가고, 참여한 회원은 joined가 true다")
    void detail_settled_afterRedisExpired() throws Exception {
        GroupPurchase groupPurchase = saveGroupPurchase();
        saveJoined(groupPurchase, buyer);
        finish(groupPurchase, GroupPurchaseStatus.CLOSED, 32, 2550);

        mockMvc.perform(get("/api/group-purchases/{id}", groupPurchase.getId()).cookie(buyerCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.currentHeadcount").value(32))
                .andExpect(jsonPath("$.data.currentPrice").value(2550))
                .andExpect(jsonPath("$.data.status").value("CLOSED"))
                .andExpect(jsonPath("$.data.nextDiscountIn").value(nullValue()))
                .andExpect(jsonPath("$.data.joined").value(true));
    }

    @Test
    @DisplayName("판매자가 취소한 공동구매는 Redis 키가 없어도 취소 시점 인원·단가로 내려가고, 참여하지 않은 회원은 joined가 false다")
    void detail_canceled_afterRedisExpired() throws Exception {
        GroupPurchase groupPurchase = saveGroupPurchase();
        finish(groupPurchase, GroupPurchaseStatus.CANCELED, 12, 2850);

        mockMvc.perform(get("/api/group-purchases/{id}", groupPurchase.getId()).cookie(buyerCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.currentHeadcount").value(12))
                .andExpect(jsonPath("$.data.currentPrice").value(2850))
                .andExpect(jsonPath("$.data.status").value("CANCELED"))
                .andExpect(jsonPath("$.data.joined").value(false));
    }

    @Test
    @DisplayName("끝난 공동구매는 Redis에 다른 값이 남아 있어도 DB의 최종 인원·단가를 쓴다")
    void detail_finished_prefersFinalFiguresOverRedis() throws Exception {
        GroupPurchase groupPurchase = saveGroupPurchase();
        Long id = groupPurchase.getId();
        finish(groupPurchase, GroupPurchaseStatus.CLOSED, 32, 2550);
        redisTemplate.opsForValue().set(GroupPurchaseRedisKeys.headcount(id), "31");
        redisTemplate.opsForValue().set(GroupPurchaseRedisKeys.price(id), "2700");
        redisKeys = List.of(GroupPurchaseRedisKeys.headcount(id), GroupPurchaseRedisKeys.price(id));

        mockMvc.perform(get("/api/group-purchases/{id}", id).cookie(buyerCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.currentHeadcount").value(32))
                .andExpect(jsonPath("$.data.currentPrice").value(2550));
    }

    private GroupPurchase saveGroupPurchase() {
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
                .closeAt(LocalDateTime.now(clock).plusDays(3).withNano(0))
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

    private Cookie loginAndGetCookie(String email) throws Exception {
        String json = """
                { "email": "%s", "password": "%s" }
                """.formatted(email, PASSWORD);
        return mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json))
                .andReturn().getResponse().getCookie("SESSION");
    }

    private void saveJoined(GroupPurchase groupPurchase, Member member) {
        participationRepository.save(Participation.builder()
                .groupPurchase(groupPurchase)
                .member(member)
                .quantity(1)
                .joinedAt(LocalDateTime.now(clock))
                .build());
    }

    private void finish(GroupPurchase groupPurchase, GroupPurchaseStatus status, int finalHeadcount, int finalPrice) {
        jdbcTemplate.update(
                "UPDATE group_purchase SET status = ?, final_headcount = ?, final_price = ? WHERE id = ?",
                status.name(), finalHeadcount, finalPrice, groupPurchase.getId());
    }

}