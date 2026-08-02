package com.smartfishtank.control.service;

import com.smartfishtank.common.exception.BusinessException;
import com.smartfishtank.common.exception.ErrorCode;
import com.smartfishtank.control.dto.FeedingScheduleCreateRequest;
import com.smartfishtank.control.dto.FeedingScheduleResponse;
import com.smartfishtank.control.dto.FeedingScheduleUpdateRequest;
import com.smartfishtank.control.entity.FeedingSchedule;
import com.smartfishtank.control.repository.FeedingScheduleRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

/**
 * 급여 예약 CRUD. 변경이 성공할 때마다 {@link FeedingSchedulePublisher} 로 전체 목록을 재발행한다.
 *
 * <p>🔴 <b>재발행은 커밋 이후 관점에서만 의미가 있다.</b> 저장 실패 시에는 발행하지 않아야 하므로
 * 저장 → 발행 순서를 지킨다. 발행이 실패해도 저장은 되돌리지 않는다 —
 * {@code FeedingSchedulePublisher#publishAll} 가 예외를 삼키는 이유다.
 */
@Service
@RequiredArgsConstructor
public class FeedingScheduleService {

    private final FeedingScheduleRepository repository;
    private final FeedingSchedulePublisher publisher;
    private final FeedAmountConverter feedAmountConverter;

    public List<FeedingScheduleResponse> list(Long tankId, Long userId) {
        verifyTankOwner(tankId, userId);
        return repository.findByTankIdOrderByFeedTimeAsc(tankId).stream()
                .map(FeedingScheduleResponse::from)
                .toList();
    }

    public FeedingScheduleResponse create(Long tankId, Long userId, FeedingScheduleCreateRequest request) {
        verifyTankOwner(tankId, userId);

        // amount_g 가 DB NOT NULL 이라 비워 둘 수 없다. 요청이 생략하면 서버 기본값(0.5g — 임의값)을 쓴다.
        BigDecimal amountG = request.amountG() != null
                ? request.amountG()
                : feedAmountConverter.defaultAmountG();

        FeedingSchedule saved = repository.save(FeedingSchedule.create(
                tankId, request.feedTime(), amountG, request.active(), userId, utcNow()));

        publisher.publishAll(tankId);
        return FeedingScheduleResponse.from(saved);
    }

    public FeedingScheduleResponse update(Long tankId, Long scheduleId, Long userId,
                                          FeedingScheduleUpdateRequest request) {
        verifyTankOwner(tankId, userId);

        FeedingSchedule schedule = findInTank(scheduleId, tankId);
        schedule.update(request.feedTime(), request.amountG(), request.active(), utcNow());
        FeedingSchedule saved = repository.save(schedule);

        publisher.publishAll(tankId);
        return FeedingScheduleResponse.from(saved);
    }

    public void delete(Long tankId, Long scheduleId, Long userId) {
        verifyTankOwner(tankId, userId);

        repository.delete(findInTank(scheduleId, tankId));

        publisher.publishAll(tankId);
    }

    /**
     * 어항 소유권 검사.
     *
     * <p>{@code LivestockService#verifyTankOwner} 와 동일한 방식이다. 새로 발명하면
     * 어항 권한 규칙이 두 벌이 되어 한쪽만 고쳐지는 사고가 난다.
     *
     * @throws BusinessException 어항이 없으면 {@code TANK_NOT_FOUND}(404),
     *                           내 어항이 아니면 {@code TANK_FORBIDDEN}(403)
     */
    private void verifyTankOwner(Long tankId, Long userId) {
        Long ownerId = repository.findTankOwnerId(tankId)
                .orElseThrow(() -> new BusinessException(ErrorCode.TANK_NOT_FOUND));

        if (!ownerId.equals(userId)) {
            throw new BusinessException(ErrorCode.TANK_FORBIDDEN);
        }
    }

    /**
     * 해당 어항에 속한 예약 1건.
     *
     * <p>{@code scheduleId} 만으로 찾으면 {@code /tanks/1/feeding-schedules/99} 로
     * 다른 어항의 예약을 조작할 수 있다.
     */
    private FeedingSchedule findInTank(Long scheduleId, Long tankId) {
        return repository.findByScheduleIdAndTankId(scheduleId, tankId)
                .orElseThrow(() -> new BusinessException(ErrorCode.FEEDING_SCHEDULE_NOT_FOUND));
    }

    /** 기존 테이블들과 기준을 맞춘다 — 전부 UTC 다. */
    private LocalDateTime utcNow() {
        return LocalDateTime.now(ZoneOffset.UTC);
    }
}
