package com.ttuk.notification;

import com.ttuk.grouppurchase.GroupPurchase;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Component
@RequiredArgsConstructor
public class NotificationOutboxWriter {

    private final NotificationOutboxRepository outboxRepository;
    private final JsonMapper jsonMapper;
    private final ApplicationEventPublisher eventPublisher;

    // 공동구매를 저장하는 트랜잭션 안에서만 부른다. 같은 트랜잭션이어야 공동구매가 저장되면 알림 기록도 반드시 남고, 롤백되면 함께 사라진다. 이벤트는 커밋된 뒤에 "바로 보내기"로 처리된다.
    @Transactional(propagation = Propagation.MANDATORY)
    public void saveNewGroupPurchase(GroupPurchase groupPurchase) {

        String payload = jsonMapper.writeValueAsString(new NewGroupPurchasePayload(groupPurchase.getCategory().getId(), groupPurchase.getTitle()));
        NotificationOutbox outbox = outboxRepository.save(NotificationOutbox.builder()
                .groupPurchase(groupPurchase)
                .type(NotificationType.NEW_GROUP_PURCHASE)
                .payload(payload)
                .build());
        eventPublisher.publishEvent(NotificationOutboxMessage.from(outbox));

    }

    // 판매자 취소로 공동구매를 CANCELED로 바꾸는 트랜잭션 안에서만 부른다. 같은 트랜잭션이어야 취소가 저장되면 알림 기록도 반드시 남고,
    // 롤백되면 함께 사라진다. 이벤트는 커밋된 뒤에 "바로 보내기"로 처리된다.
    @Transactional(propagation = Propagation.MANDATORY)
    public void saveGroupPurchaseCanceled(GroupPurchase groupPurchase, String reason){

        String payload = jsonMapper.writeValueAsString(new GroupPurchaseCanceledPayload(groupPurchase.getTitle(), reason));
        NotificationOutbox outbox = outboxRepository.save(NotificationOutbox.builder()
                .groupPurchase(groupPurchase)
                .type(NotificationType.GROUP_PURCHASE_CANCELED)
                .payload(payload)
                .build());
        eventPublisher.publishEvent(NotificationOutboxMessage.from(outbox));

    }


}
