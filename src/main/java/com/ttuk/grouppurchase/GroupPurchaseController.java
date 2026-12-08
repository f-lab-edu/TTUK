package com.ttuk.grouppurchase;

import com.ttuk.global.auth.Login;
import com.ttuk.global.auth.LoginMember;
import com.ttuk.global.auth.RequireRole;
import com.ttuk.global.response.ApiResponse;
import com.ttuk.global.response.PageResponse;
import com.ttuk.grouppurchase.dto.*;
import com.ttuk.grouppurchase.live.GroupPurchaseLiveService;
import com.ttuk.member.MemberRole;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/group-purchases")
public class GroupPurchaseController {

    private final GroupPurchaseService groupPurchaseService;
    private final GroupPurchaseQueryService groupPurchaseQueryService;
    private final GroupPurchaseLiveService groupPurchaseLiveService;

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @RequireRole(MemberRole.SELLER)
    public ResponseEntity<ApiResponse<GroupPurchaseCreateResponse>> create(
            @Login LoginMember loginMember,
            @Valid @RequestPart("request") GroupPurchaseCreateRequest request,
            @RequestPart(value = "images", required = false) List<MultipartFile> images) {

        GroupPurchaseCreateResponse response = groupPurchaseService.create(loginMember.memberId(), request, images);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(response));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<PageResponse<GroupPurchaseSummaryResponse>>> list(
            @Valid GroupPurchaseListRequest request ){

        PageResponse<GroupPurchaseSummaryResponse> response = groupPurchaseQueryService.findOpenList(request);
        return ResponseEntity.ok(ApiResponse.success(response));
    }

    @GetMapping("/{groupPurchaseId}")
    public ResponseEntity<ApiResponse<GroupPurchaseDetailResponse>> detail(@PathVariable Long groupPurchaseId,
                                                                           @Login LoginMember loginMember){
        return ResponseEntity.ok(ApiResponse.success(groupPurchaseQueryService.findDetail(groupPurchaseId, loginMember.memberId())));
    }

    @PostMapping("/{groupPurchaseId}/cancel")
    @RequireRole(MemberRole.SELLER)
    public ResponseEntity<ApiResponse<GroupPurchaseCancelResponse>> cancel(
            @PathVariable Long groupPurchaseId,
            @Login LoginMember loginMember,
            @Valid @RequestBody GroupPurchaseCancelRequest request) {

        GroupPurchaseCancelResponse response =
                groupPurchaseService.cancel(loginMember.memberId(), groupPurchaseId, request);
        return ResponseEntity.ok(ApiResponse.success(response));

    }

    @GetMapping(value = "/{groupPurchaseId}/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public ResponseEntity<SseEmitter> stream(@PathVariable Long groupPurchaseId) throws IOException {

        Optional<SseEmitter> emitter = groupPurchaseLiveService.connect(groupPurchaseId);
        if(emitter.isEmpty()) {
            return ResponseEntity.noContent().build();
        }
        return ResponseEntity.ok(emitter.get());

    }

}