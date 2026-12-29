package com.ttuk.notification;

import com.ttuk.grouppurchase.GroupPurchase;
import com.ttuk.member.Member;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;

// 회원별 알림함. 워커가 구독자 수만큼 JdbcTemplate으로 한꺼번에 INSERT하고(NotificationWriter), JPA로는 읽음 처리만 한다.
// 같은 아웃박스에서 온 알림은 회원당 한 줄만 들어가도록 (outbox_id, member_id) UNIQUE로 막는다.
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(
        uniqueConstraints = @UniqueConstraint(
                name = "uk_notification_outbox_member",
                columnNames = {"outbox_id", "member_id"}),
        indexes = {
                @Index(name = "idx_notification_member_id", columnList = "member_id, id"),
                @Index(name = "idx_notification_member_read", columnList = "member_id, is_read")
        })
public class Notification {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "member_id", foreignKey = @ForeignKey(name = "fk_notification_member"))
    private Member member;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "group_purchase_id", foreignKey = @ForeignKey(name = "fk_notification_group_purchase"))
    private GroupPurchase groupPurchase;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 30)
    private NotificationType type;

    @Column(nullable = false, length = 255)
    private String message;

    @JdbcTypeCode(SqlTypes.TINYINT)
    @Column(name = "is_read", nullable = false)
    private boolean read;

    @Column(nullable = false)
    private LocalDateTime createdAt;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "outbox_id", foreignKey = @ForeignKey(name = "fk_notification_outbox"))
    private NotificationOutbox outbox;

    private LocalDateTime readAt;

    public boolean isOwnedBy(Long memberId){
        return member.getId().equals(memberId);

    }

    // 이미 읽은 알림은 처음 읽은 시각을 그대로 둔다(같은 요청을 여러 번 보내도 결과가 같음).
    public void markReadAt(LocalDateTime now) {
        if (read) {
            return;
        }
        this.read = true;
        this.readAt = now;
    }

}