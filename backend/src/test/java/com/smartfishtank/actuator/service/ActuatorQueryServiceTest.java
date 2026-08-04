package com.smartfishtank.actuator.service;

import com.smartfishtank.actuator.dto.ActuatorStatusItem;
import com.smartfishtank.actuator.dto.ActuatorStatusResponse;
import com.smartfishtank.control.entity.Actuator;
import com.smartfishtank.control.entity.ActuatorState;
import com.smartfishtank.control.entity.ActuatorType;
import com.smartfishtank.actuator.repository.ActuatorStatusRepository;
import com.smartfishtank.alert.service.TankAccessGuard;
import com.smartfishtank.common.exception.BusinessException;
import com.smartfishtank.common.exception.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 조회 응답의 모양 규칙.
 *
 * <p>핵심은 <b>배열이 항상 같은 길이·같은 순서</b>라는 것이다. 홈 화면이 고정 그리드를 그리는데
 * 길이가 달라지면 칸이 흔들리고, 없는 장치를 빼면 "장치가 사라진 것" 과 "아직 모르는 것" 을
 * 구분할 수 없게 된다.
 */
class ActuatorQueryServiceTest {

    private static final long TANK_ID = 1L;
    private static final long USER_ID = 7L;

    private ActuatorStatusRepository repository;
    private TankAccessGuard guard;
    private ActuatorQueryService service;

    @BeforeEach
    void setUp() {
        repository = mock(ActuatorStatusRepository.class);
        guard = mock(TankAccessGuard.class);
        service = new ActuatorQueryService(repository, guard);
    }

    private Actuator row(ActuatorType type, ActuatorState state, LocalDateTime updatedAt) {
        return new Actuator(1L, TANK_ID, type, "장치", state, null, updatedAt, updatedAt);
    }

    @Test
    @DisplayName("DB 가 비어 있어도 전 종류를 UNKNOWN 으로 내린다 — 빈 배열을 주지 않는다")
    void 행이_없어도_고정_길이다() {
        when(repository.findByTankId(TANK_ID)).thenReturn(List.of());

        ActuatorStatusResponse response = service.getStatuses(TANK_ID, USER_ID);

        assertThat(response.actuators())
                .hasSize(ActuatorType.values().length)
                .allSatisfy(item -> {
                    assertThat(item.state()).isEqualTo(ActuatorState.UNKNOWN);
                    // null 은 "아직 한 번도 받은 적 없음" 을 뜻한다. 0 이나 현재시각으로 채우면 거짓말이 된다.
                    assertThat(item.updatedAt()).isNull();
                });
    }

    @Test
    @DisplayName("응답 순서는 ActuatorType 선언 순으로 고정된다")
    void 순서가_고정이다() {
        when(repository.findByTankId(TANK_ID)).thenReturn(List.of(
                // DB 가 돌려주는 순서를 일부러 뒤섞는다 — 정렬을 DB 에 기대고 있으면 여기서 깨진다.
                row(ActuatorType.FEEDER, ActuatorState.OFF, null),
                row(ActuatorType.AIR_PUMP, ActuatorState.ON, null)));

        ActuatorStatusResponse response = service.getStatuses(TANK_ID, USER_ID);

        assertThat(response.actuators())
                .extracting(ActuatorStatusItem::type)
                .containsExactly(ActuatorType.values());
    }

    @Test
    @DisplayName("HEATER 는 하드웨어에 대응 장치가 없어 언제나 UNKNOWN 이다")
    void 히터는_UNKNOWN_이다() {
        LocalDateTime now = LocalDateTime.of(2026, 8, 2, 5, 11, 3);
        when(repository.findByTankId(TANK_ID)).thenReturn(List.of(
                row(ActuatorType.COOLING_FAN, ActuatorState.OFF, now),
                row(ActuatorType.AIR_PUMP, ActuatorState.ON, now),
                row(ActuatorType.WATER_PUMP, ActuatorState.ON, now)));

        ActuatorStatusResponse response = service.getStatuses(TANK_ID, USER_ID);

        assertThat(response.actuators())
                .filteredOn(item -> item.type() == ActuatorType.HEATER)
                .singleElement()
                .satisfies(item -> assertThat(item.state()).isEqualTo(ActuatorState.UNKNOWN));
    }

    @Test
    @DisplayName("updatedAt 을 그대로 실어 보낸다 — retain 된 죽은 값을 FE 가 구분할 유일한 단서다")
    void 갱신시각을_내린다() {
        LocalDateTime now = LocalDateTime.of(2026, 8, 2, 5, 11, 3);
        when(repository.findByTankId(TANK_ID))
                .thenReturn(List.of(row(ActuatorType.AIR_PUMP, ActuatorState.ON, now)));

        ActuatorStatusResponse response = service.getStatuses(TANK_ID, USER_ID);

        assertThat(response.actuators())
                .filteredOn(item -> item.type() == ActuatorType.AIR_PUMP)
                .singleElement()
                .satisfies(item -> assertThat(item.updatedAt()).isEqualTo(now));
    }

    @Test
    @DisplayName("권한 검사를 통과하지 못하면 조회하지 않고 그대로 던진다")
    void 권한이_없으면_던진다() {
        doThrow(new BusinessException(ErrorCode.TANK_FORBIDDEN))
                .when(guard).verifyMember(anyLong(), anyLong());

        assertThatThrownBy(() -> service.getStatuses(TANK_ID, USER_ID))
                .isInstanceOf(BusinessException.class);

        // 빈 목록을 돌려주면 FE 가 "장치 없음" 으로 그려 아무도 이상을 눈치채지 못한다.
        verify(repository, org.mockito.Mockito.never()).findByTankId(anyLong());
    }

    @Test
    @DisplayName("표시 순서 목록이 ActuatorType 전체를 덮는다 — 나중에 값이 늘면 여기서 걸린다")
    void 표시_순서가_전체를_덮는다() {
        assertThat(ActuatorQueryService.coversAllTypes()).isTrue();
    }
}
