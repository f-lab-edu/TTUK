package com.ttuk.notification;

import com.ttuk.notification.dto.NotificationListRequest;
import com.ttuk.notification.dto.NotificationListResponse;
import com.ttuk.notification.dto.NotificationResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@Transactional(readOnly=true)
@RequiredArgsConstructor
public class NotificationQueryService {

    private final NotificationQueryRepository queryRepository;

    // size보다 하나 더 읽어서, 넘치면 다음 장이 있다고 본다(전체 개수를 세지 않음).
    public NotificationListResponse findList(Long memberId, NotificationListRequest request){

        int size = request.size();
        List<NotificationResponse> rows = queryRepository.findList(memberId, request.unreadOnly(), request.cursor(), size + 1);

        boolean hasNext = rows.size() > size;
        List<NotificationResponse> content = hasNext ? rows.subList(0, size) : rows;
        Long nextCursor = hasNext ? content.getLast().notificationId() : null;

        long unreadCount = queryRepository.countUnread(memberId);
        return new NotificationListResponse(unreadCount, content, hasNext, nextCursor);

    }

}
