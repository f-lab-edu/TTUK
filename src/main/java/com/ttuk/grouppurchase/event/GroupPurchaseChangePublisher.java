package com.ttuk.grouppurchase.event;

import com.ttuk.grouppurchase.GroupPurchaseChangeType;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

// 인원·단가·상태가 바뀐 공동구매의 변경 이벤트를 발행한다. 참여·참여 취소·정산·판매자 취소가 함께 쓴다.
// 리스너는 부른 스레드에서 실행되고, 트랜잭션 안에서 부르면 커밋 뒤에 실행된다(GroupPurchaseBroadcastListener).
@Component
@RequiredArgsConstructor
public class GroupPurchaseChangePublisher {

    private final ApplicationEventPublisher eventPublisher;

    public void publishChanged(Long groupPurchaseId, GroupPurchaseChangeType changeType) {
        eventPublisher.publishEvent(new GroupPurchaseChangedEvent(groupPurchaseId, changeType));
    }

}