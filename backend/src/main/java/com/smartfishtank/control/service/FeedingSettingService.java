package com.smartfishtank.control.service;

import com.smartfishtank.alert.service.TankAccessGuard;
import com.smartfishtank.control.dto.FeedingSettingResponse;
import com.smartfishtank.control.dto.FeedingSettingUpdateRequest;
import com.smartfishtank.control.dto.FeedingSettings;
import com.smartfishtank.control.repository.FeedingSettingRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;
import java.time.ZoneOffset;

/**
 * 급여 설정 조회·저장. 저장이 커밋된 뒤 기기로 예약 목록을 재발행한다.
 *
 * <h2>🔴 권한 기준을 구성원으로 바꿨다 (S15P11E205-249)</h2>
 *
 * <p>삭제된 {@code FeedingScheduleService} 는 <b>소유자</b> 기준이었다.
 *
 * <pre>
 * Long ownerId = repository.findTankOwnerId(tankId).orElseThrow(...);
 * if (!ownerId.equals(userId)) throw new BusinessException(TANK_FORBIDDEN);
 * </pre>
 *
 * <p>그러면 센서 어항({@code tank_id=1}, {@code owner_id=1})에서 <b>user 1 외 전원이 403</b> 이다.
 * 그 어항은 모든 사용자가 {@code tank_member} 로 들어가는 공용 어항이라
 * 소유자 기준은 사실상 "나 말고 아무도 못 씀" 이 된다.
 *
 * <p>{@code TankAccessGuard.verifyMember} 는 {@code GET/PUT /settings}·알림함·장치 상태 등
 * 13개 엔드포인트가 이미 쓰는 기준이다. 여기도 맞춘다 — <b>같은 화면의 두 저장 버튼이
 * 서로 다른 권한 기준을 가지면 하나만 403 이 나고 원인을 찾기 어렵다.</b>
 *
 * <h2>저장 → 커밋 → 발행 순서</h2>
 *
 * <p>{@code afterCommit} 에서 발행한다. 커밋 전에 발행하면 저장이 롤백됐는데
 * 기기에는 새 예약이 남는다. 발행 실패는 저장을 되돌리지 않는다 —
 * {@link FeedingSchedulePublisher#publishAll} 가 예외를 삼키는 이유다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FeedingSettingService {

    private final FeedingSettingRepository repository;
    private final FeedingSchedulePublisher publisher;
    private final TankAccessGuard tankAccessGuard;

    @Transactional(readOnly = true)
    public FeedingSettingResponse get(Long tankId, Long userId) {
        // 조회보다 먼저다. 순서를 바꾸면 남의 어항에 대해서도 설정 존재 여부가 새어 나간다.
        tankAccessGuard.verifyMember(tankId, userId);

        return FeedingSettingResponse.of(
                repository.find(tankId).orElseGet(FeedingSettings::none));
    }

    @Transactional
    public FeedingSettingResponse update(Long tankId, Long userId,
                                         FeedingSettingUpdateRequest request) {
        tankAccessGuard.verifyMember(tankId, userId);

        FeedingSettings settings = request.toSettings();
        repository.upsert(tankId, settings, LocalDateTime.now(ZoneOffset.UTC));   // BE-NFR-010

        TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        publisher.publishAll(tankId);
                    }
                });

        log.info("[feeder] 급여 설정 저장 tankId={} time={} amountG={} active={}",
                tankId, settings.feedTime(), settings.amountG(), settings.active());

        return FeedingSettingResponse.of(settings);
    }
}
