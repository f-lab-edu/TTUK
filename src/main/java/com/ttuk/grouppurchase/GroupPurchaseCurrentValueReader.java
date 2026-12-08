package com.ttuk.grouppurchase;

import com.ttuk.grouppurchase.redis.GroupPurchaseLiveReader;
import com.ttuk.grouppurchase.redis.GroupPurchaseLiveValue;
import com.ttuk.participation.ParticipationRepository;
import com.ttuk.participation.dto.JoinedHeadcount;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class GroupPurchaseCurrentValueReader {

    private final GroupPurchaseLiveReader liveReader;
    private final GroupPurchaseRepository groupPurchaseRepository;
    private final ParticipationRepository participationRepository;

    public Map<Long, GroupPurchaseLiveValue> findCurrentValues(List<Long> groupPurchaseIds) {

        Map<Long, GroupPurchaseLiveValue> values = new HashMap<>(liveReader.findLiveValues(groupPurchaseIds));

        List<Long> missingIds = new ArrayList<>();
        for (Long id : groupPurchaseIds) {
            GroupPurchaseLiveValue live = values.get(id);
            if (live == null || live.headcount() == null || live.price() == null) {
                missingIds.add(id);
            }
        }
        if (missingIds.isEmpty()) {
            return values;
        }

        log.warn("Redis 인원·단가 없음: DB JOINED 인원과 할인 정책으로 계산함. groupPurchaseIds={}", missingIds);
        Map<Long, Integer> headcounts = new HashMap<>();
        for (JoinedHeadcount joined : participationRepository.countJoinedHeadcounts(missingIds)) {
            headcounts.put(joined.groupPurchaseId(), Math.toIntExact(joined.headcount()));
        }
        for (GroupPurchase groupPurchase : groupPurchaseRepository.findAllById(missingIds)) {
            int headcount = headcounts.getOrDefault(groupPurchase.getId(), 0);
            int price = groupPurchase.discountPolicy().priceAt(headcount);
            values.put(groupPurchase.getId(), new GroupPurchaseLiveValue(headcount, price));
        }
        return values;

    }

}