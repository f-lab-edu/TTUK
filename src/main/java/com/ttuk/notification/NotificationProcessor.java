package com.ttuk.notification;

import com.ttuk.category.CategoryReader;
import com.ttuk.category.MemberCategoryRepository;
import com.ttuk.category.dto.CategorySubscriber;
import com.ttuk.category.dto.CategorySummary;
import com.ttuk.participation.ParticipationRepository;
import com.ttuk.grouppurchase.GroupPurchase;
import com.ttuk.grouppurchase.GroupPurchaseRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

// 아웃박스 메시지 하나를 받는 사람별 알림으로 펼쳐 저장한다.
// 구독자는 1,000명씩 이어 읽고 묶음마다 따로 커밋한다. 중간에 실패해 다시 처리해도 이미 저장된 줄은 UNIQUE로 넘어간다.
@Slf4j
@Component
@RequiredArgsConstructor
public class NotificationProcessor {

    static final int CHUNK_SIZE = 1000;

    private final GroupPurchaseRepository groupPurchaseRepository;
    private final Clock clock;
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

        long startedAt = System.nanoTime();
        NewGroupPurchasePayload payload = readNewGroupPurchasePayload(message);
        if (!isStillOpen(message.groupPurchaseId())) {
            log.info("새 공동구매 알림 건너뜀: 이미 취소·마감됨. outboxId={}, groupPurchaseId={}", message.outboxId(), message.groupPurchaseId());
            return;
        }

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

        // 처리 시간은 다시 처리의 MIN_IDLE(5분)보다 충분히 짧아야 한다. 값이 맞는지 이 로그로 확인한다.
        long elapsedMs = Duration.ofNanos(System.nanoTime() - startedAt).toMillis();
        log.info("새 공동구매 알림 저장. outboxId={}, groupPurchaseId={}, count={}, elapsedMs={}", message.outboxId(), message.groupPurchaseId(), savedCount, elapsedMs);

    }

    private NewGroupPurchasePayload readNewGroupPurchasePayload(NotificationOutboxMessage message){
        NewGroupPurchasePayload payload;
        try {
            payload = jsonMapper.readValue(message.payload(), NewGroupPurchasePayload.class);
        } catch (JacksonException e) {
            throw new InvalidNotificationMessageException("payload를 읽을 수 없음. outboxId=" + message.outboxId(), e);
        }

        if (message.groupPurchaseId() == null
                || payload.categoryId() == null || payload.title() == null || payload.title().isBlank()) {
            throw new InvalidNotificationMessageException("payload에 필요한 값이 없음. outboxId=" + message.outboxId());
        }
        return payload;

    }

    // 메시지는 등록 시점 값으로 만들어진다. 처리가 늦어지는 사이 판매자가 취소했거나 마감이 지났으면 "열렸어요"를 보내지 않는다.
    // 판단은 참여 가능 여부와 같은 규칙(OPEN이고 마감 전)을 쓴다. 공동구매 행이 없어도 보내지 않는다.
    private boolean isStillOpen(Long groupPurchaseId) {
        Optional<GroupPurchase> found = groupPurchaseRepository.findById(groupPurchaseId);
        return found.isPresent() && found.get().isJoinableAt(LocalDateTime.now(clock));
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