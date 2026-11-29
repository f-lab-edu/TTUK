package com.ttuk.grouppurchase.dto;

import com.ttuk.grouppurchase.DiscountPolicy;
import com.ttuk.grouppurchase.DiscountType;
import com.ttuk.grouppurchase.GroupPurchaseChangeType;
import com.ttuk.grouppurchase.GroupPurchaseStatus;
import com.ttuk.grouppurchase.redis.GroupPurchaseLiveState;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class GroupPurchaseLiveMessageTest {

    private static final Long ID = 7L;
    private static final long VERSION = 1764208800124L;
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 27, 11, 0);
    private static final LocalDateTime BEFORE_CLOSE = NOW.plusDays(3);
    private static final LocalDateTime AFTER_CLOSE = NOW.minusMinutes(1);
    private static final DiscountPolicy POLICY = new DiscountPolicy(3000, 2500, DiscountType.RATE, 5, 10);

    @Test
    @DisplayName("진행 중이면 Redis 상태·인원·단가와 다음 할인까지 남은 인원·그때 단가를 담는다")
    void open() {
        GroupPurchaseLiveState state = state(GroupPurchaseStatus.OPEN, 12, 2850, 50, BEFORE_CLOSE);

        GroupPurchaseLiveMessage message = of(GroupPurchaseChangeType.JOINED, state);

        assertThat(message).isEqualTo(new GroupPurchaseLiveMessage(
                ID, VERSION, GroupPurchaseChangeType.JOINED, GroupPurchaseStatus.OPEN, 12, 2850, 8, 2700));
    }

    @Test
    @DisplayName("Redis 상태가 없으면 변경 종류의 대신 쓸 상태를 쓴다 (정산 → CLOSED)")
    void statusMissing_closed() {
        GroupPurchaseLiveState state = state(null, 50, 2500, 50, AFTER_CLOSE);

        GroupPurchaseLiveMessage message = of(GroupPurchaseChangeType.CLOSED, state);

        assertThat(message).isEqualTo(new GroupPurchaseLiveMessage(
                ID, VERSION, GroupPurchaseChangeType.CLOSED, GroupPurchaseStatus.CLOSED, 50, 2500, null, null));
    }

    @Test
    @DisplayName("Redis 상태가 없고 대신 쓸 상태가 OPEN이어도 마감 시각이 지났으면 CLOSED이고 다음 할인은 없다")
    void statusMissing_afterClose() {
        GroupPurchaseLiveState state = state(null, 12, 2850, 50, AFTER_CLOSE);

        GroupPurchaseLiveMessage message = of(GroupPurchaseChangeType.JOIN_REVERTED, state);

        assertThat(message).isEqualTo(new GroupPurchaseLiveMessage(
                ID, VERSION, GroupPurchaseChangeType.JOIN_REVERTED, GroupPurchaseStatus.CLOSED, 12, 2850, null, null));
    }

    @Test
    @DisplayName("Redis 상태가 OPEN이어도 마감 시각이 지났으면 CLOSED이고 다음 할인은 없다")
    void openAfterClose() {
        GroupPurchaseLiveState state = state(GroupPurchaseStatus.OPEN, 12, 2850, 50, AFTER_CLOSE);

        GroupPurchaseLiveMessage message = of(GroupPurchaseChangeType.LEFT, state);

        assertThat(message.status()).isEqualTo(GroupPurchaseStatus.CLOSED);
        assertThat(message.nextDiscountIn()).isNull();
        assertThat(message.nextPrice()).isNull();
    }

    @Test
    @DisplayName("판매자가 취소했으면 CANCELED이고 다음 할인은 없다")
    void canceled() {
        GroupPurchaseLiveState state = state(GroupPurchaseStatus.CANCELED, 12, 2850, 50, BEFORE_CLOSE);

        GroupPurchaseLiveMessage message = of(GroupPurchaseChangeType.CANCELED, state);

        assertThat(message.status()).isEqualTo(GroupPurchaseStatus.CANCELED);
        assertThat(message.nextDiscountIn()).isNull();
        assertThat(message.nextPrice()).isNull();
    }

    @Test
    @DisplayName("인원·단가 키가 없으면 인원 0, 단가는 기본가로 계산한다")
    void headcountAndPriceMissing() {
        GroupPurchaseLiveState state = state(GroupPurchaseStatus.OPEN, null, null, 50, BEFORE_CLOSE);

        GroupPurchaseLiveMessage message = of(GroupPurchaseChangeType.LEFT, state);

        assertThat(message.currentHeadcount()).isZero();
        assertThat(message.currentPrice()).isEqualTo(3000);
        assertThat(message.nextDiscountIn()).isEqualTo(10);
        assertThat(message.nextPrice()).isEqualTo(2850);
    }

    @Test
    @DisplayName("다음 할인 단계가 정원을 넘으면 다음 할인은 없다")
    void nextDiscountOverMaxHeadcount() {
        GroupPurchaseLiveState state = state(GroupPurchaseStatus.OPEN, 12, 2850, 15, BEFORE_CLOSE);

        GroupPurchaseLiveMessage message = of(GroupPurchaseChangeType.JOINED, state);

        assertThat(message.status()).isEqualTo(GroupPurchaseStatus.OPEN);
        assertThat(message.nextDiscountIn()).isNull();
        assertThat(message.nextPrice()).isNull();
    }

    private GroupPurchaseLiveMessage of(GroupPurchaseChangeType changeType, GroupPurchaseLiveState state) {
        return GroupPurchaseLiveMessage.of(ID, changeType, changeType.statusWhenMissing(), state, NOW);
    }

    private GroupPurchaseLiveState state(GroupPurchaseStatus status, Integer headcount, Integer price,
                                         Integer maxHeadcount, LocalDateTime closeAt) {
        return new GroupPurchaseLiveState(VERSION, status, headcount, price, POLICY, maxHeadcount, closeAt);
    }
}