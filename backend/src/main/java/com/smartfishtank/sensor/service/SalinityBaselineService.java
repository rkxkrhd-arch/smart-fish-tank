package com.smartfishtank.sensor.service;

import com.smartfishtank.alert.service.TankAccessGuard;
import com.smartfishtank.sensor.dto.SalinityBaseline;
import com.smartfishtank.sensor.dto.SalinityBaselineResponse;
import com.smartfishtank.sensor.dto.SalinityBaselineUpdateRequest;
import com.smartfishtank.sensor.repository.TankBaselineRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

/**
 * 기준 염도 조회·수정. {@code S15P11E205-252}.
 *
 * <h2>왜 필요했나</h2>
 *
 * <p>온보딩에서 한 번 입력한 뒤 <b>고칠 경로가 아예 없었다.</b> {@code baseline_salinity} 에
 * 쓰는 코드가 {@code OnboardingRepository} 하나뿐이었고, 앱의 염분 저장 버튼은
 * "API 가 준비되면 연결됩니다" 알림만 띄웠다.
 *
 * <p>기준값은 <b>실제 수조를 재서 넣는 값</b>이라 물을 갈거나 소금을 더하면 바뀐다.
 * 고칠 수 없으면 그 뒤의 모든 염분 추정이 옛 기준으로 계산된다.
 *
 * <h2>🔴 발행하지 않는다 — 자동제어·급여 설정과 다른 점이다</h2>
 *
 * <p>{@code TankSettingService} 와 {@code FeedingSettingService} 는 저장 뒤
 * {@code afterCommit} 에서 MQTT 로 발행한다. <b>여기는 발행할 곳이 없다.</b>
 * 기준 염도는 백엔드가 수위에서 염도를 역산할 때만 쓰는 값이고, 펌웨어는
 * 염도를 모른다 — HW 에 염도 센서가 없고 {@code control/config} 계약에도 그 키가 없다
 * (펌웨어는 정확히 네 키만 받고 모르는 키가 있으면 메시지 전체를 거부한다).
 *
 * <p>대신 <b>다음 telemetry 에서 자동으로 반영된다.</b> {@code TelemetryService} 가
 * 기준값을 캐시하지 않고 매 메시지마다 다시 읽으므로, 저장하면 5초 안에 새 기준으로
 * {@code SALINITY} 행이 나온다. 그 클래스 주석이 캐시를 두지 않는 이유로 정확히 이것을 적어 뒀다.
 *
 * <h2>어느 어항을 넘겨야 하는가</h2>
 *
 * <p>🔴 <b>센서 어항이다.</b> FE 는 {@code sensorTankId}({@code POST /users} 응답)를 넘긴다.
 * 개인 어항({@code myTankId})을 넘기면 <b>저장은 200 으로 성공하고 계산에는 반영되지 않는다</b> —
 * {@code TelemetryService} 가 {@code DEMO_TANK_ID}(=1) 의 기준값만 읽기 때문이다.
 * 자동제어 토글 화면이 이미 같은 규율을 쓴다({@code mobile/app/manual-control.tsx} 가
 * {@code getSensorTankId()} 를 넘긴다).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SalinityBaselineService {

    private final TankBaselineRepository repository;

    /**
     * 어항 접근 검사. {@code SecurityConfig} 의 {@code PUBLIC_PATHS} 에
     * {@code /api/v1/tanks/**} 가 들어 있어 필터 체인이 이 경로를 지켜주지 않는다 —
     * 인가는 여기서 명시적으로 한다({@code ActuatorQueryService} 주석과 같은 근거).
     */
    private final TankAccessGuard tankAccessGuard;

    /**
     * 기준 염도. 설정된 적 없으면 <b>세 값이 {@code null} 인 응답</b>이고 404 가 아니다 —
     * 근거는 {@link SalinityBaselineResponse#unset()} 에 있다.
     */
    @Transactional(readOnly = true)
    public SalinityBaselineResponse get(Long tankId, Long userId) {
        tankAccessGuard.verifyMember(tankId, userId);

        return repository.findBaseline(tankId)
                .map(SalinityBaselineResponse::of)
                .orElseGet(SalinityBaselineResponse::unset);
    }

    /**
     * 기준 염도를 바꾼다. 입력은 SG, 저장은 ppt다 — 변환은
     * {@link TankBaselineRepository#upsertBaselineFromSg} 한 곳에서만 한다.
     *
     * <p>과거 {@code SALINITY} 행을 다시 계산하지 않는다. 그 값들은 <b>그 시점의 기준으로
     * 계산된 사실</b>이고, 지금 기준으로 덮으면 관측한 적 없는 값이 관측된 것처럼 남는다
     * ({@code SalinityCalculator} 의 "보간하지 마라" 와 같은 원칙).
     * 경계는 응답의 {@code baselineAt} 이 말해 준다.
     *
     * <p>저장 뒤 값을 다시 읽는다. 넘겨받은 SG 로 응답을 조립하면 <b>저장된 값과
     * 응답이 갈라질 수 있다</b> — {@code DECIMAL(10,4)} 반올림과 SG 왕복 환산에서
     * 마지막 자리가 달라진다. 화면에 남는 값은 DB 에 있는 값이어야 한다.
     */
    @Transactional
    public SalinityBaselineResponse update(Long tankId, Long userId,
                                           SalinityBaselineUpdateRequest request) {
        tankAccessGuard.verifyMember(tankId, userId);

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        repository.upsertBaselineFromSg(tankId, request.sg(), now);

        Optional<SalinityBaseline> saved = repository.findBaseline(tankId);

        log.info("[salinity] 기준 염도 변경 (tankId={} userId={} sg={} ppt={})",
                tankId, userId, request.sg(), saved.map(SalinityBaseline::ppt).orElse(null));

        return saved.map(SalinityBaselineResponse::of).orElseGet(SalinityBaselineResponse::unset);
    }
}
