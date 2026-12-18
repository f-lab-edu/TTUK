package com.ttuk.notification;

import com.ttuk.global.entity.BaseTimeEntity;
import com.ttuk.grouppurchase.GroupPurchase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;

// 보낼 알림을 공동구매 데이터와 같은 트랜잭션에 남겨 두는 표(트랜잭셔널 아웃박스).
// DB 커밋과 Redis XADD는 하나로 묶을 수 없어서, 커밋 뒤 XADD가 실패해도 여기 남은 PENDING을 다시 보낸다.
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(indexes = @Index(name = "idx_notification_outbox_status_id", columnList = "status, id"))
public class NotificationOutbox extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "group_purchase_id",
            foreignKey = @ForeignKey(name = "fk_notification_outbox_group_purchase"))
    private GroupPurchase groupPurchase;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 30)
    private NotificationType type;

    // 알림 종류마다 필요한 값이 달라 JSON으로 둔다. 엔티티에서 객체로 꺼내 쓰지 않으므로
    // 문자열로 들고 있고, 만드는 쪽과 읽는 쪽(알림 워커)이 JsonMapper로 직렬화한다.
    @Column(nullable = false, columnDefinition = "json")
    private String payload;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 20)
    private NotificationOutboxStatus status;

    private LocalDateTime publishedAt;

    // 다시 보내기(릴레이)가 실패한 횟수와 다음 시도 시각. 정산 재시도(settleFailCount·nextSettleAt)와 같은 방식이다.
    @Column(nullable = false)
    private int retryCount;

    private LocalDateTime nextRetryAt;

    @Builder
    private NotificationOutbox(GroupPurchase groupPurchase, NotificationType type, String payload) {
        this.groupPurchase = groupPurchase;
        this.type = type;
        this.payload = payload;
        this.status = NotificationOutboxStatus.PENDING;
    }

}
