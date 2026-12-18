package com.ttuk.notification;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;

@Component
@RequiredArgsConstructor
public class NotificationOutboxPublisher {

    private final NotificationStreamRepository streamRepository;
    private final NotificationOutboxRepository outboxRepository;
    private final Clock clock;

    // Stream에 넣은 뒤 PUBLISHED로 표시한다. 넣기는 성공했는데 표시 전에 실패하면 PENDING으로 남아 다시 보내기가 한 번 더 넣는다(중복). 중복은 알림을 저장할 때 (outbox_id, member_id) UNIQUE가 거른다.
    public void publish(NotificationOutboxMessage message){
        streamRepository.add(message);
        outboxRepository.markPublished(message.outboxId(), LocalDateTime.now(clock));
    }

}
