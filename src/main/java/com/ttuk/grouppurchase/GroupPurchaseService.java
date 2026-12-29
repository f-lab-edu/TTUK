// src/main/java/com/ttuk/grouppurchase/GroupPurchaseService.java
package com.ttuk.grouppurchase;

import com.ttuk.category.Category;
import com.ttuk.category.CategoryRepository;
import com.ttuk.global.error.BusinessException;
import com.ttuk.global.error.ErrorCode;
import com.ttuk.global.storage.S3ImageStorage;
import com.ttuk.grouppurchase.GroupPurchaseImageValidator.ValidatedImage;
import com.ttuk.grouppurchase.dto.GroupPurchaseCancelRequest;
import com.ttuk.grouppurchase.dto.GroupPurchaseCancelResponse;
import com.ttuk.grouppurchase.dto.GroupPurchaseCreateRequest;
import com.ttuk.grouppurchase.dto.GroupPurchaseCreateResponse;
import com.ttuk.grouppurchase.event.GroupPurchaseChangePublisher;
import com.ttuk.grouppurchase.event.GroupPurchaseCreatedEvent;
import com.ttuk.grouppurchase.redis.GroupPurchaseCancelOutcome;
import com.ttuk.grouppurchase.redis.GroupPurchaseCancelResult;
import com.ttuk.grouppurchase.redis.GroupPurchaseRedisRepository;
import com.ttuk.member.Member;
import com.ttuk.member.MemberRepository;
import com.ttuk.notification.NotificationOutboxWriter;
import com.ttuk.participation.ParticipationRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Slf4j
@Service
@RequiredArgsConstructor
public class GroupPurchaseService {

    private static final Duration MIN_OPEN_DURATION = Duration.ofHours(1);
    private static final Duration MAX_OPEN_DURATION = Duration.ofDays(7);

    private final GroupPurchaseRepository groupPurchaseRepository;
    private final GroupPurchaseImageRepository groupPurchaseImageRepository;
    private final CategoryRepository categoryRepository;
    private final MemberRepository memberRepository;
    private final GroupPurchaseImageValidator imageValidator;
    private final S3ImageStorage imageStorage;
    private final TransactionTemplate transactionTemplate;
    private final ApplicationEventPublisher eventPublisher;
    private final GroupPurchaseChangePublisher changePublisher;
    private final Clock clock;
    private final GroupPurchaseRedisRepository groupPurchaseRedisRepository;
    private final ParticipationRepository participationRepository;
    private final NotificationOutboxWriter notificationOutboxWriter;

    public GroupPurchaseCreateResponse create(Long sellerId, GroupPurchaseCreateRequest request,
                                              List<MultipartFile> images) {
        validateDiscountRule(request);
        validateCloseAt(request.closeAt());
        if (!categoryRepository.existsById(request.categoryId())) {
            throw new BusinessException(ErrorCode.CATEGORY_NOT_FOUND);
        }
        List<ValidatedImage> validatedImages = imageValidator.validate(images);

        List<String> imageKeys = uploadImages(validatedImages);
        try {
            return transactionTemplate.execute(status -> save(sellerId, request, imageKeys));
        } catch (RuntimeException e) {
            imageStorage.deleteAllQuietly(imageKeys);
            throw e;
        }
    }

    public GroupPurchaseCancelResponse cancel(Long sellerId, Long groupPurchaseId, GroupPurchaseCancelRequest request) {

        Optional<GroupPurchase> found = groupPurchaseRepository.findById(groupPurchaseId);
        if(found.isEmpty()){
            throw new BusinessException(ErrorCode.GROUP_PURCHASE_NOT_FOUND);
        }

        GroupPurchase groupPurchase = found.get();
        if(!groupPurchase.isSoldBy(sellerId)){
            throw new BusinessException(ErrorCode.NOT_GROUP_PURCHASE_OWNER);
        }

        if(groupPurchase.getStatus() != GroupPurchaseStatus.OPEN){
            throw new BusinessException(ErrorCode.GROUP_PURCHASE_NOT_OPEN);
        }

        LocalDateTime now = LocalDateTime.now(clock);

        GroupPurchaseCancelResult result = groupPurchaseRedisRepository.cancelGroupPurchase(groupPurchaseId);
        if(result.outcome() == GroupPurchaseCancelOutcome.NOT_INITIALIZED){
            result = initializeAndRetryCancel(groupPurchase, now);
        }

        return switch (result.outcome()) {
            case CANCELED -> saveCanceled(groupPurchase, request.reason(), result, now);
            case ALREADY_CANCELED -> finishPendingCancel(groupPurchase, request.reason(), result, now);
            case NOT_OPEN -> throw new BusinessException(ErrorCode.GROUP_PURCHASE_NOT_OPEN);
            case INVALID_STATE -> throw new IllegalStateException(
                    "Redis 인원·단가 값이 올바르지 않습니다. groupPurchaseId=" + groupPurchaseId);
            case NOT_INITIALIZED -> throw new IllegalStateException(
                    "초기화 후에도 Redis 키가 없습니다. groupPurchaseId=" + groupPurchaseId);
        };

    }

    private List<String> uploadImages(List<ValidatedImage> images) {
        List<String> keys = new ArrayList<>(images.size());
        try {
            for (ValidatedImage image : images) {
                keys.add(imageStorage.upload(image.file(), image.type()));
            }
        } catch (RuntimeException e) {
            imageStorage.deleteAllQuietly(keys);
            throw e;
        }
        return keys;
    }

    private GroupPurchaseCreateResponse save(Long sellerId, GroupPurchaseCreateRequest request,
                                             List<String> imageKeys) {
        Member seller = memberRepository.getReferenceById(sellerId);
        Category category = categoryRepository.getReferenceById(request.categoryId());

        GroupPurchase saved = groupPurchaseRepository.save(GroupPurchase.builder()
                .seller(seller)
                .category(category)
                .title(request.title())
                .description(request.description())
                .unit(request.unit())
                .basePrice(request.basePrice())
                .floorPrice(request.floorPrice())
                .discountType(request.discountType())
                .discountValue(request.discountValue())
                .discountStepSize(request.discountStepSize())
                .maxHeadcount(request.maxHeadcount())
                .closeAt(request.closeAt())
                .build());

        List<GroupPurchaseImage> images = new ArrayList<>(imageKeys.size());
        for (int order = 0; order < imageKeys.size(); order++) {
            images.add(GroupPurchaseImage.builder()
                    .groupPurchase(saved)
                    .imageKey(imageKeys.get(order))
                    .sortOrder(order)
                    .build());
        }
        groupPurchaseImageRepository.saveAll(images);
        notificationOutboxWriter.saveNewGroupPurchase(saved);

        eventPublisher.publishEvent(GroupPurchaseCreatedEvent.from(saved));
        return GroupPurchaseCreateResponse.from(saved, imageStorage.toUrl(imageKeys.get(0)));
    }

    private void validateDiscountRule(GroupPurchaseCreateRequest request) {
        if (request.floorPrice() > request.basePrice()) {
            throw new BusinessException(ErrorCode.INVALID_DISCOUNT_RULE);
        }
        if (!request.discountType().isValidValue(request.discountValue(), request.basePrice())) {
            throw new BusinessException(ErrorCode.INVALID_DISCOUNT_RULE);
        }
        if (request.maxHeadcount() != null && request.maxHeadcount() < request.discountStepSize()) {
            throw new BusinessException(ErrorCode.INVALID_DISCOUNT_RULE);
        }
    }

    private void validateCloseAt(LocalDateTime closeAt) {
        LocalDateTime now = LocalDateTime.now(clock);
        if (closeAt.isBefore(now.plus(MIN_OPEN_DURATION)) || closeAt.isAfter(now.plus(MAX_OPEN_DURATION))) {
            throw new BusinessException(ErrorCode.INVALID_CLOSE_AT);
        }
    }

    private GroupPurchaseCancelResult initializeAndRetryCancel(GroupPurchase groupPurchase, LocalDateTime now){

        if(!groupPurchase.isJoinableAt(now)){
            throw new BusinessException(ErrorCode.GROUP_PURCHASE_NOT_OPEN);
        }

        Long groupPurchaseId = groupPurchase.getId();
        List<Long> joinedMemberIds = participationRepository.findJoinedMemberIds(groupPurchaseId);
        groupPurchaseRedisRepository.restore(GroupPurchaseCreatedEvent.from(groupPurchase), joinedMemberIds);
        return groupPurchaseRedisRepository.cancelGroupPurchase(groupPurchaseId);

    }

    // reopen은 DB 취소가 예외로 실패해(아웃박스 저장 실패 포함, 둘은 한 트랜잭션이라 함께 롤백됨) DB가 OPEN으로 남았을 때만 한다.
    // 0행이면 그 순간 DB가 이미 OPEN이 아니라는 뜻(다른 취소 요청이 먼저 마무리함)이라,
    // Redis를 되돌리면 DB는 CANCELED인데 Redis는 OPEN이 되어 취소된 공동구매가 참여를 받게 된다.
    private GroupPurchaseCancelResponse saveCanceled(GroupPurchase groupPurchase, String reason, GroupPurchaseCancelResult result, LocalDateTime now) {

        Long groupPurchaseId = groupPurchase.getId();
        int updated;

        try {
            updated = cancelAndRecordNotification(groupPurchase, reason, result, now);
        } catch (RuntimeException e) {
            reopenRedis(groupPurchaseId, e);
            throw e;
        }

        if(updated == 0){
            log.warn("판매자 취소: Redis는 이번 요청이 CANCELED로 바꿨지만 DB가 이미 OPEN이 아님. "
                    + "다른 요청이 먼저 마무리한 것으로 보고 Redis를 되돌리지 않음. groupPurchaseId={}", groupPurchaseId);
            throw new BusinessException(ErrorCode.GROUP_PURCHASE_NOT_OPEN);
        }

        changePublisher.publishChanged(groupPurchaseId, GroupPurchaseChangeType.CANCELED);
        return cancelResponse(groupPurchaseId, reason, result, now);

    }

    private GroupPurchaseCancelResponse finishPendingCancel(GroupPurchase groupPurchase, String reason, GroupPurchaseCancelResult result, LocalDateTime now) {

        Long groupPurchaseId = groupPurchase.getId();
        if(cancelAndRecordNotification(groupPurchase, reason, result, now) == 0){
            throw new BusinessException(ErrorCode.GROUP_PURCHASE_NOT_OPEN);
        }
        log.info("판매자 취소: Redis에서 이미 취소된 공동구매의 DB 기록을 마무리함. groupPurchaseId={}", groupPurchaseId);
        changePublisher.publishChanged(groupPurchaseId, GroupPurchaseChangeType.CANCELED);
        return cancelResponse(groupPurchaseId, reason, result, now);

    }

    // DB 취소와 알림 아웃박스를 한 트랜잭션으로 묶는다. 둘 다 저장되거나 둘 다 롤백된다.
    // 0행이면 다른 요청이 먼저 취소를 마무리하며 아웃박스를 남겼으므로 여기서는 남기지 않는다(알림 중복 방지).
    private int cancelAndRecordNotification(GroupPurchase groupPurchase, String reason, GroupPurchaseCancelResult result, LocalDateTime now) {

        return transactionTemplate.execute(status -> {
            int updated = groupPurchaseRepository.cancelOpen(groupPurchase.getId(), reason, result.headcount(), result.price(), now);
            if (updated == 1) {
                notificationOutboxWriter.saveGroupPurchaseCanceled(groupPurchase, reason);
            }
            return updated;
        });

    }

    private void reopenRedis(Long groupPurchaseId, RuntimeException cause){

        try {
            if(!groupPurchaseRedisRepository.reopenGroupPurchase(groupPurchaseId)){
                log.warn("판매자 취소 보상: 되돌릴 CANCELED 상태가 없음. groupPurchaseId={}", groupPurchaseId);
            }
        } catch (RuntimeException reopenFailure){
            cause.addSuppressed(reopenFailure);
            log.error("판매자 취소 보상 실패: Redis는 CANCELED, DB는 OPEN. 판매자가 다시 요청하면 마무리됨. groupPurchaseId={}", groupPurchaseId, reopenFailure);
        }

    }

    private GroupPurchaseCancelResponse cancelResponse(Long groupPurchaseId, String reason, GroupPurchaseCancelResult result, LocalDateTime now) {

        return new GroupPurchaseCancelResponse(groupPurchaseId, GroupPurchaseStatus.CANCELED, reason, now, result.participantCount());

    }
}