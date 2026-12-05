package com.ttuk.notification.live;

import com.ttuk.notification.NotificationRepository;
import com.ttuk.notification.dto.NotificationLiveMessage;
import com.ttuk.notification.dto.NotificationLiveRow;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.List;

// 모든 서버가 받는다. 이 서버에 연결된 회원 중 그 아웃박스의 알림을 받은 사람을 DB에서 찾아 SSE로 보낸다.
@Slf4j
@Component
@RequiredArgsConstructor
public class NotificationLiveSubscriber implements MessageListener {

    static final int MEMBER_CHUNK_SIZE = 1000;

    private final NotificationLiveEmitters emitters;
    private final NotificationRepository notificationRepository;
    private final JsonMapper jsonMapper;

    // 연결된 회원이 없으면 DB를 조회하지 않는다. 실패해도 알림은 알림함에 있으므로 로그만 남긴다.
    @Override
    public void onMessage(Message message, byte[] pattern) {

        String payload = new String(message.getBody(), StandardCharsets.UTF_8);
        try {
            Long outboxId = Long.valueOf(payload);
            List<Long> memberIds = List.copyOf(emitters.connectedMemberIds());

            for (int from = 0; from < memberIds.size(); from += MEMBER_CHUNK_SIZE) {
                List<Long> chunk = memberIds.subList(from, Math.min(from + MEMBER_CHUNK_SIZE, memberIds.size()));
                for (NotificationLiveRow row : notificationRepository.findLiveRows(outboxId, chunk)) {
                    emitters.sendNotification(row.memberId(), row.notificationId(),
                            jsonMapper.writeValueAsString(NotificationLiveMessage.from(row)));
                }
            }
        } catch (RuntimeException e) {
            log.warn("알림 SSE 전달 실패. payload={}", payload, e);
        }

    }


}
