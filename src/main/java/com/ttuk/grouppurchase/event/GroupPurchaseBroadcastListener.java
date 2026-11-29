package com.ttuk.grouppurchase.event;

import com.ttuk.grouppurchase.dto.GroupPurchaseLiveMessage;
import com.ttuk.grouppurchase.redis.GroupPurchaseLivePublisher;
import com.ttuk.grouppurchase.redis.GroupPurchaseLiveState;
import com.ttuk.grouppurchase.redis.GroupPurchaseRedisRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Optional;

@Slf4j
@Component
@RequiredArgsConstructor
public class GroupPurchaseBroadcastListener {

        private final GroupPurchaseRedisRepository groupPurchaseRedisRepository;
        private final GroupPurchaseLivePublisher groupPurchaseLivePublisher;
        private final Clock clock;

        @TransactionalEventListener(fallbackExecution = true)
        public void broadcast(GroupPurchaseChangedEvent event){

            try {

                Optional<GroupPurchaseLiveState> state = groupPurchaseRedisRepository.takeBroadcastState(event.groupPurchaseId());
                if(state.isEmpty()){
                    log.debug("방송할 Redis 상태 없음 groupPurchaseId={}, changeType={}", event.groupPurchaseId(), event.changeType());
                    return;
                }

                GroupPurchaseLiveMessage message = GroupPurchaseLiveMessage.of(
                        event.groupPurchaseId(),
                        event.changeType(),
                        event.changeType().statusWhenMissing(),
                        state.get(),
                        LocalDateTime.now(clock));
                groupPurchaseLivePublisher.publish(message);

            } catch (RuntimeException e) {
                log.warn("실시간 방송 실패 groupPurchaseId={}, changeType={}", event.groupPurchaseId(), event.changeType(), e);
            }

        }

}
