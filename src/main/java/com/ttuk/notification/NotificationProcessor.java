package com.ttuk.notification;

import com.ttuk.category.CategoryReader;
import com.ttuk.category.MemberCategoryRepository;
import com.ttuk.category.dto.CategorySubscriber;
import com.ttuk.category.dto.CategorySummary;
import com.ttuk.participation.ParticipationRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

// 아웃박스 메시지 하나를 받는 사람별 알림으로 펼쳐 저장한다.
// 구독자는 1,000명씩 이어 읽고 묶음마다 따로 커밋한다. 중간에 실패해 다시 처리해도 이미 저장된 줄은 UNIQUE로 넘어간다.
@Slf4j
@Component
@RequiredArgsConstructor
public class NotificationProcessor {

    static final int CHUNK_SIZE = 1000;

    private final MemberCategoryRepository memberCategoryRepository;
    private final CategoryReader categoryReader;
    private final NotificationWriter notificationWriter;
    private final JsonMapper jsonMapper;
    private final ParticipationRepository participationRepository;

    public void process(NotificationOutboxMessage message){
        switch (message.type()){

            case NEW_GROUP_PURCHASE -> notifySubscribers(message);
            case GROUP_PURCHASE_CANCELED -> notifyParticipants(message);

        }
    }

    private void notifySubscribers(NotificationOutboxMessage message) {

        NewGroupPurchasePayload payload = readNewGroupPurchasePayload(message);
        NotificationContent content = new NotificationContent(message.outboxId(), message.groupPurchaseId(), message.type(), newGroupPurchaseMessage(payload));

        long afterId = 0L;
        int savedCount = 0;

        while (true){
            List<CategorySubscriber> subscribers = memberCategoryRepository.findSubscribersAfter(payload.categoryId(), afterId, Limit.of(CHUNK_SIZE));
            if(subscribers.isEmpty()){
                break;
            }

            List<Long> memberIds = subscribers.stream().map(CategorySubscriber::memberId).toList();
            notificationWriter.saveAll(content, memberIds);
            savedCount += memberIds.size();

            if (subscribers.size() < CHUNK_SIZE) {
                break;
            }
            afterId = subscribers.getLast().subscriptionId();
        }

        log.info("새 공동구매 알림 저장. outboxId={}, groupPurchaseId={}, count={}", message.outboxId(), message.groupPurchaseId(), savedCount);

    }

    private NewGroupPurchasePayload readNewGroupPurchasePayload(NotificationOutboxMessage message){
        NewGroupPurchasePayload payload;
        try {
            payload = jsonMapper.readValue(message.payload(), NewGroupPurchasePayload.class);
        } catch (JacksonException e) {
            throw new InvalidNotificationMessageException("payload를 읽을 수 없음. outboxId=" + message.outboxId(), e);
        }

        if (payload.categoryId() == null || payload.title() == null || payload.title().isBlank()) {
            throw new InvalidNotificationMessageException("payload에 필요한 값이 없음. outboxId=" + message.outboxId());
        }
        return payload;

    }

    private String newGroupPurchaseMessage(NewGroupPurchasePayload payload){

        String categoryName = categoryReader.findAll().categories().stream()
                .filter(category -> category.categoryId().equals(payload.categoryId()))
                .map(CategorySummary::name)
                .findFirst()
                .orElse(null);

        if(categoryName == null){
            return "구독한 카테고리에 '%s' 공동구매가 열렸어요".formatted(payload.title());
        }
        return "구독한 %s 카테고리에 '%s' 공동구매가 열렸어요".formatted(categoryName, payload.title());

    }

    // 판매자 취소는 그 공동구매의 JOINED 참여자에게 보낸다(판매자 취소 뒤에도 참여는 JOINED로 남음).
    private void notifyParticipants(NotificationOutboxMessage message){

        GroupPurchaseCanceledPayload payload = readGroupPurchaseCanceledPayload(message);
        NotificationContent content = new NotificationContent(message.outboxId(), message.groupPurchaseId(), message.type(), canceledMessage(payload));
        long afterMemberId = 0L;
        int savedCount = 0;

        while (true) {

            List<Long> memberIds = participationRepository.findJoinedMemberIdsAfter(message.groupPurchaseId(), afterMemberId, Limit.of(CHUNK_SIZE));
            if(memberIds.isEmpty()){
                break;
            }

            notificationWriter.saveAll(content, memberIds);
            savedCount += memberIds.size();

            if (memberIds.size() < CHUNK_SIZE) {
                break;
            }
            afterMemberId = memberIds.getLast();
        }

        log.info("공동구매 취소 알림 저장. outboxId={}, groupPurchaseId={}, count={}", message.outboxId(), message.groupPurchaseId(), savedCount);

    }

    private GroupPurchaseCanceledPayload readGroupPurchaseCanceledPayload(NotificationOutboxMessage message){

        GroupPurchaseCanceledPayload payload;
        try {
            payload = jsonMapper.readValue(message.payload(), GroupPurchaseCanceledPayload.class);
        } catch (JacksonException e) {
            throw new InvalidNotificationMessageException("payload를 읽을 수 없음. outboxId=" + message.outboxId(), e);
        }

        if (message.groupPurchaseId() == null
                || payload.title() == null || payload.title().isBlank()
                || payload.reason() == null || payload.reason().isBlank()) {
            throw new InvalidNotificationMessageException("payload에 필요한 값이 없음. outboxId=" + message.outboxId());
        }
        return payload;

    }

    private String canceledMessage(GroupPurchaseCanceledPayload payload){
        return "[%s] 판매자가 공동구매를 취소했습니다. 사유: %s".formatted(payload.title(), payload.reason());
    }

}
