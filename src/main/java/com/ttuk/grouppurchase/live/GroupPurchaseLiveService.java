package com.ttuk.grouppurchase.live;

import com.ttuk.global.error.BusinessException;
import com.ttuk.global.error.ErrorCode;
import com.ttuk.grouppurchase.GroupPurchaseQueryRepository;
import com.ttuk.grouppurchase.GroupPurchaseStatus;
import com.ttuk.grouppurchase.dto.GroupPurchaseDetailRow;
import com.ttuk.grouppurchase.dto.GroupPurchaseLiveMessage;
import com.ttuk.grouppurchase.redis.GroupPurchaseLiveState;
import com.ttuk.grouppurchase.redis.GroupPurchaseRedisRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Optional;

@Slf4j
@Service
@RequiredArgsConstructor
public class GroupPurchaseLiveService {

    public static final String SNAPSHOT_EVENT = "snapshot";
    private static final Duration CONNECTION_TIMEOUT = Duration.ofMinutes(30);
    private static final long NO_VERSION = 0L;


    private final GroupPurchaseQueryRepository queryRepository;
    private final GroupPurchaseRedisRepository redisRepository;
    private final GroupPurchaseLiveEmitters emitters;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    // 끝난 공동구매(DB 상태가 OPEN이 아니거나 마감 시각이 지남)면 비어 있다. 숫자가 더 바뀌지 않으니 연결하지 않고, 컨트롤러가 204로 응답해 브라우저가 다시 연결하지 않게 한다.
    public Optional<SseEmitter> connect(Long groupPurchaseId) throws IOException {

        Optional<GroupPurchaseDetailRow> found = queryRepository.findDetail(groupPurchaseId);
        if(found.isEmpty()){
            throw new BusinessException(ErrorCode.GROUP_PURCHASE_NOT_FOUND);
        }

        GroupPurchaseDetailRow row = found.get();
        LocalDateTime now = LocalDateTime.now(clock);
        if (row.status().displayedAt(row.closeAt(), now) != GroupPurchaseStatus.OPEN) {
            return Optional.empty();
        }

        // 등록을 snapshot보다 먼저 한다. 그래야 snapshot을 읽은 뒤 들어온 변경도 이 연결로 온다.
        SseEmitter emitter = new SseEmitter(CONNECTION_TIMEOUT.toMillis());
        emitters.add(groupPurchaseId, emitter);
        try {
            GroupPurchaseLiveMessage snapshot = snapshot(row, now);
            emitter.send(SseEmitter.event()
                    .name(SNAPSHOT_EVENT)
                    .id(String.valueOf(snapshot.version()))
                    .data(jsonMapper.writeValueAsString(snapshot)));
        } catch (IOException | RuntimeException e) {
            emitters.remove(groupPurchaseId, emitter);
            throw e;
        }
        return Optional.of(emitter);

    }

    private GroupPurchaseLiveMessage snapshot(GroupPurchaseDetailRow row, LocalDateTime now){
        return GroupPurchaseLiveMessage.of(row.groupPurchaseId(), null, row.status(), readLiveState(row), now);
    }

    // Redis에 키가 없거나 조회가 실패하면 상세 조회가 Redis 없이 보여 주는 값(인원 0, 단가 기본가, DB 상태와 같아지도록 빈 상태를 만든다. version 0은 이후 어떤 방송보다 작아 화면이 버리지 않는다.
    private GroupPurchaseLiveState readLiveState(GroupPurchaseDetailRow row) {

        try {

            Optional<GroupPurchaseLiveState> state = redisRepository.takeBroadcastState(row.groupPurchaseId());
            if(state.isPresent()){
                return state.get();
            }

        } catch (DataAccessException e){
            log.error("Redis 방송 상태 조회 실패: snapshot을 DB 값으로 대신함. groupPurchaseId={}", row.groupPurchaseId(), e);
        }
        return new GroupPurchaseLiveState(NO_VERSION, null, null, null, row.discountPolicy(), row.maxHeadcount(), row.closeAt());

    }


}
