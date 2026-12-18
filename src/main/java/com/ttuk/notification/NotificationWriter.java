package com.ttuk.notification;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Types;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

// 회원 수만큼 알림을 한 번에 INSERT한다. IDENTITY 전략에서는 JPA가 INSERT를 묶어 보내지 못해 JdbcTemplate을 쓴다.
// 같은 메시지를 다시 처리해도 (outbox_id, member_id) UNIQUE에 걸린 줄은 아무것도 바꾸지 않고 넘어간다.
@Component
@RequiredArgsConstructor
public class NotificationWriter {

    private static final String INSERT_SQL = """
            insert into notification (outbox_id, member_id, group_purchase_id, type, message, is_read, created_at)
            values (?, ?, ?, ?, ?, 0, ?)
            on duplicate key update id = id
            """;

    private final JdbcTemplate jdbcTemplate;
    private final Clock clock;

    @Transactional
    public void saveAll(NotificationContent content, List<Long> memberIds){

        if (memberIds.isEmpty()) {
            return;
        }
        LocalDateTime now = LocalDateTime.now(clock);
        jdbcTemplate.batchUpdate(INSERT_SQL, memberIds, memberIds.size(), (ps, memberId) -> {
            ps.setLong(1, content.outboxId());
            ps.setLong(2, memberId);
            ps.setObject(3, content.groupPurchaseId(), Types.BIGINT);
            ps.setString(4, content.type().name());
            ps.setString(5, content.message());
            ps.setObject(6, now);
        });

    }

}
