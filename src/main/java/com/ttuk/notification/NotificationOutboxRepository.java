package com.ttuk.notification;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

public interface NotificationOutboxRepository extends JpaRepository<NotificationOutbox, Long> {

    // 등록이 커밋된 직후(바로 보내기)에도 불린다. 이 시점에 평소처럼 실행하면 이미 커밋이 끝난 트랜잭션에 들어가 UPDATE가 확정되지 않으므로, 항상 새 트랜잭션을 열어 실행하고 커밋한다.
    // PENDING일 때만 바꾸므로 바로 보내기와 다시 보내기가 둘 다 불러도 결과가 같다.
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update NotificationOutbox o
               set o.status = com.ttuk.notification.NotificationOutboxStatus.PUBLISHED,
                   o.publishedAt = :now,
                   o.updatedAt = :now
             where o.id = :outboxId
               and o.status = com.ttuk.notification.NotificationOutboxStatus.PENDING
            """)
    int markPublished(@Param("outboxId") Long outboxId, @Param("now") LocalDateTime now);

    @Query("""
            select new com.ttuk.notification.NotificationOutboxMessage(o.id, o.groupPurchase.id, o.type, o.payload)
              from NotificationOutbox o
             where o.status = com.ttuk.notification.NotificationOutboxStatus.PENDING
               and o.createdAt <= :createdBefore
             order by o.id
            """)
    List<NotificationOutboxMessage> findRelayTargets(@Param("createdBefore") LocalDateTime createdBefore, Limit limit);


}
