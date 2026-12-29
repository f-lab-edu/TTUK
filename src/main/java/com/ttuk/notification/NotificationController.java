package com.ttuk.notification;

import com.ttuk.global.auth.Login;
import com.ttuk.global.auth.LoginMember;
import com.ttuk.global.response.ApiResponse;
import com.ttuk.notification.dto.NotificationListRequest;
import com.ttuk.notification.dto.NotificationListResponse;
import com.ttuk.notification.live.NotificationLiveService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;

@RestController
@RequestMapping("/api/notifications")
@RequiredArgsConstructor
public class NotificationController {

    private final NotificationLiveService notificationLiveService;
    private final NotificationQueryService notificationQueryService;

    // 로그인한 회원이면 역할과 상관없이 연결한다.
    @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@Login LoginMember loginMember) throws IOException {
        return notificationLiveService.connect(loginMember.memberId());
    }

    // 로그인한 회원이면 역할과 상관없이 자기 알림을 본다.
    @GetMapping
    public ResponseEntity<ApiResponse<NotificationListResponse>> list(@Login LoginMember loginMember,
                                                                      @Valid NotificationListRequest request) {

        NotificationListResponse response = notificationQueryService.findList(loginMember.memberId(), request);
        return ResponseEntity.ok(ApiResponse.success(response));

    }

}