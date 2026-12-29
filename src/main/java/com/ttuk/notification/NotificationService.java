package com.ttuk.notification;

import com.ttuk.global.error.BusinessException;
import com.ttuk.global.error.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;

@Service
@Transactional
@RequiredArgsConstructor
public class NotificationService {

    private final NotificationRepository notificationRepository;
    private final Clock clock;

    // 없으면 404, 남의 알림이면 403, 이미 읽었으면 그대로(204).
    public void markRead(Long memberId, Long notificationId){

        Notification notification = notificationRepository.findById(notificationId).orElseThrow(() -> new BusinessException(ErrorCode.NOTIFICATION_NOT_FOUND));
        if(!notification.isOwnedBy(memberId)){
            throw new BusinessException(ErrorCode.NOT_NOTIFICATION_OWNER);
        }

        notification.markReadAt(LocalDateTime.now(clock));

    }

    // 조건에 member_id가 있어 남의 알림은 바뀌지 않으므로 본인 확인이 필요 없다.
    public void markAllRead(Long memberId){

        notificationRepository.markAllRead(memberId, LocalDateTime.now(clock));

    }

}
