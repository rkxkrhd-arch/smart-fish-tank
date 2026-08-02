package com.smartfishtank.actuator.service;

import com.smartfishtank.actuator.dto.ActuatorStatusItem;
import com.smartfishtank.actuator.dto.ActuatorStatusResponse;
import com.smartfishtank.control.entity.Actuator;
import com.smartfishtank.control.entity.ActuatorState;
import com.smartfishtank.control.entity.ActuatorType;
import com.smartfishtank.actuator.repository.ActuatorStatusRepository;
import com.smartfishtank.alert.service.TankAccessGuard;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 액추에이터 상태 조회.
 *
 * <p>홈 화면 하단의 장치 칸이 유일한 소비자다. 그 화면은 지금 값이 <b>코드에 박혀 있어</b>
 * 히터가 언제나 ON 으로 보인다({@code mobile/app/(tabs)/home.tsx:21-53}). 이 API 가 그것을 대체한다.
 */
@Service
@RequiredArgsConstructor
public class ActuatorQueryService {

    /**
     * 응답 순서. FE 그리드 순서와 맞춘다.
     *
     * <p>{@link ActuatorType} 선언 순서를 그대로 쓴다 — 두 곳에 순서를 두면 언젠가 어긋나고,
     * 그때 화면에서 아이콘만 뒤바뀌어 <b>버그로 보이지 않는 버그</b>가 된다.
     */
    private static final List<ActuatorType> DISPLAY_ORDER = List.of(ActuatorType.values());

    private final ActuatorStatusRepository actuatorRepository;

    /**
     * 어항 접근 검사.
     *
     * <p>🔴 {@code SecurityConfig} 의 필터 체인은 이 경로를 지켜주지 않는다.
     * {@code PUBLIC_PATHS} 에 {@code "/api/v1/tanks/**"} 가 <b>이미 들어 있어서</b>
     * (사용자 인증 -58 구현 전까지의 임시 개방) 아무 검사 없이 통과한다.
     * 컨트롤러에 인가 코드가 없는 다른 조회 API 를 보고 "체인이 처리한다" 고 읽으면 안 된다 —
     * 그 경로들도 똑같이 열려 있는 것이다.
     *
     * <p>{@code alert} 패키지에 있는 것이 어색하지만 그대로 쓴다. 방금 머지된 파일을 옮기면
     * 그 위에 쌓고 있는 다른 브랜치가 깨진다. 404/403 의미가 한 곳에 모여 있는 이점이
     * 패키지 이름의 어색함보다 크다 — {@code common} 이전은 별도 티켓이다.
     */
    private final TankAccessGuard tankAccessGuard;

    /**
     * 어항의 액추에이터 상태 전체.
     *
     * <p>DB 행이 없는 종류는 {@link ActuatorState#UNKNOWN} 으로 채운다. 특히 {@code HEATER} 는
     * 하드웨어에 대응 장치가 없어({@code device_controller.py:23}) <b>영구히</b> UNKNOWN 이다.
     * 값을 지어내지 않는 것이 이 티켓의 목적이다.
     *
     * @throws com.smartfishtank.common.exception.BusinessException 어항이 없으면 404, 구성원이 아니면 403
     */
    @Transactional(readOnly = true)
    public ActuatorStatusResponse getStatuses(long tankId, long userId) {
        tankAccessGuard.verifyMember(tankId, userId);

        // 같은 (tank_id, type) 이 둘일 수 없다 — uq_actuator_tank_type 이 보장한다.
        // 그래서 toMap 의 병합 함수가 필요 없다(있으면 오히려 중복을 조용히 덮어 감춘다).
        Map<ActuatorType, Actuator> byType = actuatorRepository.findByTankId(tankId).stream()
                .collect(Collectors.toMap(Actuator::getType, Function.identity()));

        List<ActuatorStatusItem> items = DISPLAY_ORDER.stream()
                .map(type -> toItem(type, byType.get(type)))
                .toList();

        return new ActuatorStatusResponse(items);
    }

    /** 행이 없으면 {@code UNKNOWN} · {@code updatedAt=null}. null 은 "받은 적 없음" 을 뜻한다. */
    private ActuatorStatusItem toItem(ActuatorType type, Actuator actuator) {
        if (actuator == null) {
            return new ActuatorStatusItem(type, ActuatorState.UNKNOWN, null);
        }
        return new ActuatorStatusItem(type, actuator.getCurrentState(), actuator.getUpdatedAt());
    }

    /** {@link #DISPLAY_ORDER} 가 ENUM 전체를 덮는지 확인하는 용도. 테스트에서만 쓴다. */
    static boolean coversAllTypes() {
        return DISPLAY_ORDER.containsAll(Arrays.asList(ActuatorType.values()));
    }
}
