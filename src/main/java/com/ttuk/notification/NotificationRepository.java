package com.ttuk.notification;

import com.ttuk.notification.dto.NotificationLiveRow;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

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

}
