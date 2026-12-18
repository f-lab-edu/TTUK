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

    // 등록이 커밋된 직후(바로 보내기)에도 불린다. 이 시점에는 등록 트랜잭션이 이미 커밋됐지만 자원이 스레드에 남아 있어,
    // 평소처럼(REQUIRED) 실행하면 그 끝난 트랜잭션에 참여하고 Hibernate의 활성 트랜잭션 검사에서 TransactionRequiredException이 난다.
    // 그래서 항상 새 트랜잭션을 열어 실행하고 커밋한다.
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

    // 다시 보낼 PENDING. 한도만큼 실패한 행과, 실패 후 다음 시도 시각이 아직 안 된 행은 뺀다.
    @Query("""
            select new com.ttuk.notification.NotificationOutboxMessage(o.id, o.groupPurchase.id, o.type, o.payload)
              from NotificationOutbox o
             where o.status = com.ttuk.notification.NotificationOutboxStatus.PENDING
               and o.createdAt <= :createdBefore
               and o.retryCount < :maxRetries
               and (o.nextRetryAt is null or o.nextRetryAt <= :now)
             order by o.id
            """)
    List<NotificationOutboxMessage> findRelayTargets(@Param("createdBefore") LocalDateTime createdBefore,
                                                     @Param("maxRetries") int maxRetries,
                                                     @Param("now") LocalDateTime now,
                                                     Limit limit);

    // 다시 보내기가 실패한 행의 횟수를 올리고 다음 시도 시각을 미룬다.
    // PENDING일 때만 바꾼다. 그사이 바로 보내기나 다른 서버가 보냈으면 그대로 둔다.
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update NotificationOutbox o
               set o.retryCount = o.retryCount + 1,
                   o.nextRetryAt = :nextRetryAt,
                   o.updatedAt = :now
             where o.id = :outboxId
               and o.status = com.ttuk.notification.NotificationOutboxStatus.PENDING
            """)
    int recordRelayFailure(@Param("outboxId") Long outboxId,
                           @Param("nextRetryAt") LocalDateTime nextRetryAt,
                           @Param("now") LocalDateTime now);

}