package com.ttuk.notification;

import com.querydsl.core.types.Projections;
import com.querydsl.core.types.dsl.BooleanExpression;
import com.querydsl.jpa.impl.JPAQueryFactory;
import com.ttuk.notification.dto.NotificationResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.util.List;

import static com.ttuk.notification.QNotification.notification;

@Repository
@RequiredArgsConstructor
public class NotificationQueryRepository {

    private final JPAQueryFactory queryFactory;

    // 최신순(id DESC). 전체는 (member_id, id), 안 읽은 것만은 (member_id, is_read)+PK 인덱스로 정렬까지 처리한다.
    public List<NotificationResponse> findList(Long memberId, boolean unreadOnly, Long cursor, int limit) {

        return queryFactory.select(Projections.constructor(NotificationResponse.class,
                        notification.id,
                        notification.type,
                        notification.groupPurchase.id,
                        notification.message,
                        notification.read,
                        notification.createdAt))
                .from(notification)
                .where(notification.member.id.eq(memberId), unreadIf(unreadOnly), before(cursor))
                .orderBy(notification.id.desc())
                .limit(limit)
                .fetch();

    }

    // (member_id, is_read) 인덱스만 읽고 센다(커버링).
    public long countUnread(Long memberId) {

        Long count = queryFactory.select(notification.count())
                .from(notification)
                .where(notification.member.id.eq(memberId),
                        notification.read.isFalse())
                .fetchOne();

        return count == null ? 0 : count;

    }

    private BooleanExpression unreadIf(boolean unreadOnly) {

        if (!unreadOnly) {
            return null;
        }
        return notification.read.isFalse();

    }

    // 마지막으로 받은 알림보다 먼저 저장된 알림. 첫 장(cursor 없음)이면 조건을 붙이지 않는다.
    private BooleanExpression before(Long cursor) {

        if (cursor == null) {
            return null;
        }
        return notification.id.lt(cursor);

    }

}