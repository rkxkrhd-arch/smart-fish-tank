package com.smartfishtank.actuator.service;

import com.smartfishtank.actuator.dto.DeviceControlItem;
import com.smartfishtank.actuator.dto.DeviceControlResponse;
import com.smartfishtank.actuator.dto.DeviceControlUpdateRequest;
import com.smartfishtank.actuator.repository.ActuatorStatusRepository;
import com.smartfishtank.alert.service.TankAccessGuard;
import com.smartfishtank.control.entity.Actuator;
import com.smartfishtank.control.entity.ActuatorState;
import com.smartfishtank.control.entity.ActuatorType;
import com.smartfishtank.tanksetting.AutoControlSettings;
import com.smartfishtank.tanksetting.TankSettingService;
import com.smartfishtank.tanksetting.TankSettingUpdateRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 장치 제어 화면 전용 조회·저장. <b>새 저장소도 새 발행 경로도 만들지 않는다.</b>
 *
 * <p>이 클래스가 하는 일은 <b>두 축을 짝지어 주는 것</b>뿐이다.
 *
 * <pre>
 * autoEnabled   tank_setting.auto_control_*     "조건이 되면 켜라" 는 규칙이 켜져 있나
 * power         actuator.current_state          지금 실제로 GPIO 에 전기가 나가고 있나
 * </pre>
 *
 * <h2>🔴 두 값은 다르다</h2>
 *
 * <p>{@code autoEnabled=true} 인데 {@code power=OFF} 는 정상이다 —
 * 온도가 {@code coolerOnC}(펌웨어 상수 26.2 ℃)를 넘지 않았다는 뜻이다.
 * 화면이 이 둘을 한 스위치로 합치면 <b>"켰는데 왜 안 돌아?" 가 나온다.</b>
 *
 * <h2>왜 화면 전용 서비스를 따로 두나</h2>
 *
 * <p>FE 가 {@code GET /settings} 와 {@code GET /actuators} 를 각각 부르고 짝지으면
 * <b>센서 축 → 장치 매핑이 화면에 생긴다.</b> 그 매핑은 펌웨어 사실
 * ({@code auto_control.py:71-74})에서 오므로 백엔드가 소유해야 한다.
 * 두 벌이 되면 한쪽만 고치는 사고가 난다.
 *
 * <p>저장은 {@link TankSettingService} 에 위임한다 — 발행({@code control/config})과
 * 트랜잭션 동기화가 거기 있고, 그걸 복사하면 발행 규칙이 두 벌이 된다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DeviceControlService {

    /**
     * 화면 칸 순서. <b>{@code HEATER} 와 {@code FEEDER} 는 없다.</b>
     *
     * <p>{@code HEATER} — 하드웨어에 히터가 없다({@code device_controller.py:23} 의
     * {@code DEVICES = ("cooler", "air", "waterPump")}). 넣으면 영구히 {@code UNKNOWN} 인
     * 칸이 하나 남는다.
     *
     * <p>{@code FEEDER} — 자동제어 축이 아니다. 급여는 예약이고
     * {@code GET/PUT /tanks/{id}/feeding} 이 담당한다. 여기 넣으면 {@code autoEnabled} 를
     * 무엇으로 채울지 정할 수 없다.
     */
    private static final List<ActuatorType> DISPLAY_ORDER = List.of(
            ActuatorType.COOLING_FAN,
            ActuatorType.AIR_PUMP,
            ActuatorType.WATER_PUMP);

    /** 장치 → 화면 이름. FE 가 문자열을 또 갖지 않게 서버가 준다. */
    private static final Map<ActuatorType, String> LABELS = new EnumMap<>(Map.of(
            ActuatorType.COOLING_FAN, "냉각팬",
            ActuatorType.AIR_PUMP, "에어펌프",
            ActuatorType.WATER_PUMP, "물펌프"));

    private final ActuatorStatusRepository actuatorRepository;
    private final TankSettingService tankSettingService;
    private final TankAccessGuard tankAccessGuard;

    /**
     * 장치 3칸. 자동제어 설정과 실제 전원을 합쳐 준다.
     *
     * <p>권한 검사가 먼저다 — 순서를 바꾸면 남의 어항에 대해서도 장치 존재 여부가 새어 나간다.
     */
    @Transactional(readOnly = true)
    public DeviceControlResponse get(Long tankId, Long userId) {
        tankAccessGuard.verifyMember(tankId, userId);

        // TankSettingService.getSettings 가 같은 권한 검사를 한 번 더 한다.
        // 중복이지만 그쪽 규칙을 우회하지 않는 편이 안전하다 — 기준이 바뀌면 함께 바뀐다.
        AutoControlSettings auto = tankSettingService.getSettings(tankId, userId).autoControl();

        // 같은 (tank_id, type) 이 둘일 수 없다 — uq_actuator_tank_type 이 보장한다.
        Map<ActuatorType, Actuator> byType = actuatorRepository.findByTankId(tankId).stream()
                .collect(Collectors.toMap(Actuator::getType, Function.identity()));

        List<DeviceControlItem> items = DISPLAY_ORDER.stream()
                .map(type -> toItem(type, auto, byType.get(type)))
                .toList();

        return new DeviceControlResponse(items);
    }

    /**
     * 장치 토글 저장. 장치 어휘를 센서 축으로 환원해 {@link TankSettingService} 로 넘긴다.
     *
     * <p>응답으로 <b>다시 조회한 결과</b>를 준다 — 저장 직후의 {@code power} 는 아직 안 바뀐다.
     * 요청 값을 그대로 되돌려주면 화면이 "이미 켜졌다" 고 오해한다.
     * 실제 전원은 기기가 {@code device/*} 로 알려 줄 때까지 이전 값이다.
     */
    @Transactional
    public DeviceControlResponse update(Long tankId, Long userId,
                                        DeviceControlUpdateRequest request) {
        tankAccessGuard.verifyMember(tankId, userId);

        AutoControlSettings settings = request.toAutoControl();
        tankSettingService.updateSettings(tankId, userId, new TankSettingUpdateRequest(settings));

        log.info("[device] 자동제어 토글 저장 tankId={} 냉각팬={} 에어펌프={} 물펌프={}",
                tankId, request.coolingFan(), request.airPump(), request.waterPump());

        return get(tankId, userId);
    }

    /**
     * 장치 한 칸. 행이 없으면 {@code UNKNOWN} · {@code updatedAt=null} —
     * {@code null} 은 "한 번도 상태를 받은 적 없음" 을 뜻한다. 0 이나 {@code OFF} 로 채우지 않는다.
     */
    private DeviceControlItem toItem(ActuatorType type, AutoControlSettings auto, Actuator actuator) {
        return new DeviceControlItem(
                type,
                LABELS.get(type),
                autoEnabledFor(type, auto),
                actuator == null ? ActuatorState.UNKNOWN : actuator.getCurrentState(),
                actuator == null ? null : actuator.getUpdatedAt());
    }

    /**
     * 장치 → 자동제어 축. <b>이 매핑의 정본은 펌웨어다.</b>
     *
     * <pre>
     * smartFishTank_HW/auto_control.py:71-74
     *   "cooler":    {"temperature": …}
     *   "air":       {"ph": …, "ammonia": …}     → phAmmonia 로 합쳤다(S15P11E205-249)
     *   "waterPump": {"waterLevel": …}
     * </pre>
     *
     * <p>{@code DISPLAY_ORDER} 를 늘렸는데 여기를 안 고치면 컴파일이 통과하고
     * 새 장치가 <b>항상 꺼진 것처럼</b> 보인다. switch 를 exhaustive 하게 쓰지 못하는 이유는
     * {@code ActuatorType} 에 화면에 없는 값({@code HEATER}·{@code FEEDER})이 있기 때문이다.
     * 그래서 모르는 값은 예외로 드러낸다 — 조용히 {@code false} 를 돌려주지 않는다.
     */
    private boolean autoEnabledFor(ActuatorType type, AutoControlSettings auto) {
        return switch (type) {
            case COOLING_FAN -> Boolean.TRUE.equals(auto.temperature());
            case AIR_PUMP -> Boolean.TRUE.equals(auto.phAmmonia());
            case WATER_PUMP -> Boolean.TRUE.equals(auto.waterLevel());
            case HEATER, FEEDER -> throw new IllegalStateException(
                    "자동제어 축이 없는 장치가 DISPLAY_ORDER 에 들어왔다: " + type);
        };
    }
}
