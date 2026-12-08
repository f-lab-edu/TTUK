package com.ttuk.grouppurchase;

import com.ttuk.grouppurchase.redis.GroupPurchaseLiveReader;
import com.ttuk.grouppurchase.redis.GroupPurchaseLiveValue;
import com.ttuk.participation.ParticipationRepository;
import com.ttuk.participation.dto.JoinedHeadcount;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class GroupPurchaseCurrentValueReaderTest {

    @Mock
    GroupPurchaseLiveReader liveReader;

    @Mock
    GroupPurchaseRepository groupPurchaseRepository;

    @Mock
    ParticipationRepository participationRepository;

    @InjectMocks
    GroupPurchaseCurrentValueReader reader;

    @Test
    @DisplayName("Redis에 인원·단가가 있으면 그대로 쓰고 DB는 조회하지 않는다")
    void redisValues() {
        given(liveReader.findLiveValues(List.of(1L)))
                .willReturn(Map.of(1L, new GroupPurchaseLiveValue(7, 2850)));

        Map<Long, GroupPurchaseLiveValue> values = reader.findCurrentValues(List.of(1L));

        assertThat(values.get(1L)).isEqualTo(new GroupPurchaseLiveValue(7, 2850));
        verifyNoInteractions(groupPurchaseRepository, participationRepository);
    }

    @Test
    @DisplayName("Redis에 없는 공동구매만 DB JOINED 인원과 할인 정책 단가로 채운다 — 참여자가 없으면 0명·기본가")
    void fallbackToDb() {
        GroupPurchase tenJoined = groupPurchase(2L);
        GroupPurchase noJoined = groupPurchase(3L);
        given(liveReader.findLiveValues(List.of(1L, 2L, 3L)))
                .willReturn(Map.of(1L, new GroupPurchaseLiveValue(7, 2850)));
        given(participationRepository.countJoinedHeadcounts(List.of(2L, 3L)))
                .willReturn(List.of(new JoinedHeadcount(2L, 10L)));
        given(groupPurchaseRepository.findAllById(List.of(2L, 3L)))
                .willReturn(List.of(tenJoined, noJoined));

        Map<Long, GroupPurchaseLiveValue> values = reader.findCurrentValues(List.of(1L, 2L, 3L));

        assertThat(values.get(1L)).isEqualTo(new GroupPurchaseLiveValue(7, 2850));
        assertThat(values.get(2L)).isEqualTo(new GroupPurchaseLiveValue(10, tenJoined.discountPolicy().priceAt(10)));
        assertThat(values.get(3L)).isEqualTo(new GroupPurchaseLiveValue(0, 3000));
    }

    private GroupPurchase groupPurchase(Long id) {
        GroupPurchase groupPurchase = GroupPurchase.builder()
                .title("대파 한 단")
                .unit("단")
                .basePrice(3000)
                .floorPrice(2500)
                .discountType(DiscountType.RATE)
                .discountValue(5)
                .discountStepSize(10)
                .maxHeadcount(50)
                .closeAt(LocalDateTime.of(2026, 12, 1, 18, 0))
                .build();
        ReflectionTestUtils.setField(groupPurchase, "id", id);
        return groupPurchase;
    }

}