package com.smartfishtank.tanksetting;

import com.smartfishtank.alert.service.TankAccessGuard;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;
import java.time.ZoneOffset;

/**
 * 어항 설정 로직 — 이 MR 의 범위는 자동제어 4개 값의 저장·조회까지다.
 *
 * <p>모든 동작은 어항 접근 검사(BE-FR-020)를 먼저 통과해야 한다 —
 * <b>소유자가 아니라 구성원 기준</b>이다. 이유는 {@link #tankAccessGuard} 참조.
 * MQTT 발행은 {@link TankSettingPublisher} 에 자리만 있고 실제로는 하지 않는다.
 */
@Service
@RequiredArgsConstructor
public class TankSettingService {

    private final TankSettingRepository repository;
    private final TankSettingPublisher publisher;

    /**
     * 어항 접근 검사 — <b>소유자가 아니라 구성원 기준</b>이다({@code -189} 가 만든 공용 가드).
     *
     * <h4>왜 소유자 기준이면 안 되나 — 기능이 통째로 죽는다</h4>
     *
     * 자동제어 설정이 의미를 갖는 어항은 <b>하드웨어가 달린 센서 어항(tank 1) 하나뿐</b>인데,
     * 그 어항의 {@code owner_id} 는 {@code V2} 시드가 넣은 {@code user 1} 이고
     * 그 계정은 {@code password_hash='N/A'} 라 <b>로그인 자체가 불가능한 자리표시자</b>다
     * (시드 주석이 "실제 사용자가 아니다" 라고 밝힌다).
     *
     * <p>온보딩은 실사용자를 센서 어항의 <b>구성원으로만</b> 넣는다
     * ({@code OnboardingService} — {@code insertTankMember(sensorTankId, userId)}).
     * 즉 소유자 기준으로 막으면 <b>모든 실사용자가 센서 어항 설정에서 403 을 받는다.</b>
     * 더 엄격한 정책이 아니라 아무도 통과할 수 없는 정책이다.
     *
     * <p>자기 어항은 어느 쪽이든 통과한다 — 온보딩이 소유자도 구성원으로 넣기 때문이다
     * ({@code insertTankMember(myTankId, userId)}). 그래서 구성원 기준은 소유자 기준을
     * 잃는 것 없이 포함한다.
     *
     * <p>{@code LivestockService.verifyTankOwner}({@code owner_id} 기준)를 따라가지 않은 이유가
     * 이것이다. {@code TankAccessRepository.isMember} 의 javadoc 도 알림에 대해 같은 지적을 한다 —
     * "알림을 받은 사람이 그 알림을 못 읽는다".
     *
     * <p>⚠️ 가드가 {@code alert} 패키지에 있는 것은 임시다. 어항 접근 판단은 특정 도메인의
     * 지식이 아니다. {@code tank} 도메인이 생기면 그쪽으로 옮기고 여기 import 를 바꾼다 —
     * {@code TankLivestockRepository.findTankOwnerId} 주석이 이미 같은 계획을 적어 두었다.
     * 지금 내 리포지토리에 SQL 을 복사해 두면 "한쪽만 고쳐지는 날" 이 온다.
     */
    private final TankAccessGuard tankAccessGuard;

    /**
     * 자동제어 설정 조회.
     *
     * <p><b>설정 행이 없어도 404 가 아니라 기본값(전부 켜짐)이다.</b>
     * {@code tank_setting} 행은 온보딩에서 염도를 넣은 어항에만 생긴다
     * ({@code OnboardingApiTest} 의 "염도를 빼면 201 이고 tank_setting 행이 생기지 않는다" 가
     * 이 동작을 고정한다). 404 를 주면 염도를 건너뛴 사용자는 설정 화면 자체를 열 수 없고,
     * 어항은 실제로 존재하므로 {@code TANK_NOT_FOUND} 는 의미도 틀리다.
     *
     * <p>기본값이 <b>꺼짐이 아니라 켜짐</b>인 근거는 {@link AutoControlSettings#allOn()} 에 있다
     * (S15P11E205-245 — 펌웨어 기본값·컬럼 기본값과 같은 규칙으로 맞췄다).
     *
     * <p>조회는 행을 만들지 않는다. 행은 {@link #updateSettings} 의 upsert 가 만든다.
     */
    @Transactional(readOnly = true)
    public TankSettingResponse getSettings(Long tankId, Long userId) {
        // 설정 조회보다 먼저다. 순서를 바꾸면 남의 어항에 대해서도 설정 존재 여부가 새어 나간다.
        tankAccessGuard.verifyMember(tankId, userId);

        return TankSettingResponse.of(
                repository.findAutoControl(tankId)
                        .orElseGet(AutoControlSettings::allOn));
    }

    /**
     * 자동제어 설정 변경(전체 교체). 설정 행이 없으면 만든다.
     *
     * <p><b>발행 자리를 커밋 이후로 미루는 이유</b> — 지금은 {@link TankSettingPublisher} 가
     * no-op 이라 아무 차이가 없다. 문제는 이 seam 의 목적이 "나중에 한 줄만 붙이면 되게" 라는
     * 점이다. 발행을 트랜잭션 <b>안</b>에 두면 그 한 줄을 붙이는 순간
     * <b>롤백돼도 메시지는 이미 나간 상태</b>가 된다. retained 발행이라 잘못된 값이 브로커에
     * 영구히 남고, 어항이 하나뿐인 지금은 그게 곧 전체 하드웨어 상태다.
     *
     * <p>그래서 {@link TransactionSynchronization#afterCommit()} 에 걸어 둔다.
     * 커밋이 성공했을 때만 실행되고, 롤백되면 호출 자체가 없다.
     *
     * <p><b>같은 클래스 안에서 트랜잭션 메서드를 나눠 부르는 방법은 쓰지 않았다</b> —
     * 자기 호출({@code this.xxx()})은 스프링 프록시를 거치지 않아 {@code @Transactional} 이
     * 통째로 무시된다. 트랜잭션이 안 걸린 채로 "걸렸다고 믿는" 상태가 되므로
     * 위 문제를 고치려다 더 조용한 문제를 만든다.
     */
    @Transactional
    public TankSettingResponse updateSettings(Long tankId, Long userId,
                                              TankSettingUpdateRequest request) {
        tankAccessGuard.verifyMember(tankId, userId);

        AutoControlSettings settings = request.autoControl();

        // updated_by 는 V20260805_249 에서 DROP 했다 — userId 는 권한 검사에만 쓴다.
        repository.upsertAutoControl(tankId, settings,
                LocalDateTime.now(ZoneOffset.UTC));   // BE-NFR-010: UTC 기준

        TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        publisher.publishAutoControl(tankId, settings);
                    }
                });

        return TankSettingResponse.of(settings);
    }

}
