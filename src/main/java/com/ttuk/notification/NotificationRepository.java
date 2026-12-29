package com.ttuk.notification;

import com.ttuk.notification.dto.NotificationLiveRow;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

public interface NotificationRepository extends JpaRepository<Notification, Long> {

    // 한 아웃박스에서 만들어진 알림 중, 이 서버에 연결된 회원의 것만 읽는다.
    // (outbox_id, member_id) UNIQUE 인덱스로 찾는다. memberIds는 부르는 쪽에서 1,000개씩 나눠 넘긴다.
    @Query("""
            select new com.ttuk.notification.dto.NotificationLiveRow(
                       n.id, n.member.id, n.type, n.groupPurchase.id, n.message, n.createdAt)
              from Notification n
             where n.outbox.id = :outboxId
               and n.member.id in :memberIds
            """)
    List<NotificationLiveRow> findLiveRows(@Param("outboxId") Long outboxId,
                                           @Param("memberIds") Collection<Long> memberIds);


    // 내 안 읽은 알림을 한 번에 읽음으로 바꾼다. 엔티티를 하나씩 조회하지 않고 (member_id, is_read) 인덱스 범위만 고친다.
    @Transactional(propagation = Propagation.MANDATORY)
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Notification n
               set n.read = true,
                   n.readAt = :now
             where n.member.id = :memberId
               and n.read = false
            """)
    int markAllRead(@Param("memberId") Long memberId, @Param("now") LocalDateTime now);
}
