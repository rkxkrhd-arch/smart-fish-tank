package com.smartfishtank.alert.service;

import com.smartfishtank.alert.domain.Stage;
import com.smartfishtank.alert.domain.ThresholdBand;
import com.smartfishtank.alert.dto.ThresholdResponse;
import com.smartfishtank.notification.entity.AmmoniaGrade;
import com.smartfishtank.sensor.entity.AmmoniaLevel;
import com.smartfishtank.sensor.entity.SensorType;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 어항의 판정 기준을 FE 에 내려준다.
 *
 * <h2>계산하지 않는다</h2>
 *
 * 구간은 {@link SpeciesThresholdResolver} 가 이미 만든다 — {@code tank_livestock} 과
 * {@code marine_species} 를 조인해 <b>도감 범위의 교집합 ± 여유폭</b>으로 계산한다.
 * 이 클래스는 그 결과를 응답 모양으로 옮기기만 한다.
 *
 * <p>같은 계산을 여기서 다시 하면 <b>알림을 보내는 기준과 화면에 그리는 기준이 갈라진다.</b>
 * 그러면 앱은 초록불인데 알림은 빨간불인 상태가 되고, 그게 정확히 이 API 를 만든 이유다.
 *
 * <h2>도감 기준이 정본인 근거</h2>
 *
 * HW 펌웨어 상수 셋이 이 규칙에서 그대로 재현된다(2026-08-01 확인).
 *
 * <pre>
 * 급여 잠금 27.0   = 도감 상한 26.0 + 여유폭 1.0
 * 급여 해제 26.0   = 도감 상한 그대로
 * 에어펌프 7.9     = 도감 pH 하한 그대로
 * </pre>
 *
 * FE 하드코딩 표를 정본으로 삼았다면 앱과 서버는 맞고 <b>하드웨어만 어긋나는</b> 상태가 됐다.
 *
 * <h2>🔴 {@code speciesId} 를 상수로 쓰지 않는다</h2>
 *
 * {@code marine_species.species_id} 는 {@code AUTO_INCREMENT} 라 환경마다 다르다
 * (같은 흰동가리가 로컬 36 · EC2 39). 이 경로는 어항 번호만 받고 어종 번호가 등장하지 않는다 —
 * 도감은 조인으로 따라간다.
 */
@Service
@RequiredArgsConstructor
public class ThresholdQueryService {

    private final SpeciesThresholdResolver thresholdResolver;
    private final TankAccessGuard tankAccessGuard;

    @Transactional(readOnly = true)
    public ThresholdResponse getThresholds(long tankId, long userId) {
        tankAccessGuard.verifyMember(tankId, userId);

        Map<SensorType, ThresholdBand> bands = thresholdResolver.resolve(tankId);

        List<ThresholdResponse.SensorThreshold> sensors = new ArrayList<>();

        // resolve() 는 EnumMap 이라 순서가 enum 선언 순서로 고정된다.
        // 화면 항목이 요청마다 흔들리지 않아야 한다(SensorQueryService 도 같은 이유로 정렬한다).
        bands.forEach((sensorType, band) -> sensors.add(range(sensorType, band)));

        // 암모니아는 도감에 범위가 없어 resolve() 에 들어오지 않는다. 등급은 어종과 무관한
        // 고정값이라(AmmoniaLevel — "암모니아 독성은 어종과 무관하다") 여기서 붙인다.
        sensors.add(ammonia());

        return new ThresholdResponse(tankId, sensors);
    }

    /**
     * 연속값 센서의 구간.
     *
     * <p>내부 이름 {@code warnMin/warnMax} 를 {@code cautionMin/cautionMax} 로 바꿔 내보낸다.
     * {@code stage} 축에 {@code WARNING} 이 이미 있어(암모니아 {@code ALARM} 전용)
     * 그대로 쓰면 FE 가 다른 등급의 경계로 오해한다.
     */
    private ThresholdResponse.SensorThreshold range(SensorType sensorType, ThresholdBand band) {
        com.smartfishtank.notification.entity.SensorType display =
                SensorTypeBridge.toNotification(sensorType);
        int scale = display.scale();

        return ThresholdResponse.SensorThreshold.range(
                display.name(),
                display.unitSymbol(),
                scaled(band.normalMin(), scale),
                scaled(band.normalMax(), scale),
                scaled(band.warnMin(), scale),
                scaled(band.warnMax(), scale));
    }

    /** 암모니아 4단계. 구간이 아니라 목록이라 {@code kind=GRADE} 다. */
    private ThresholdResponse.SensorThreshold ammonia() {
        com.smartfishtank.notification.entity.SensorType display =
                com.smartfishtank.notification.entity.SensorType.AMMONIA;

        List<ThresholdResponse.Grade> grades = Arrays.stream(AmmoniaGrade.values())
                .map(grade -> new ThresholdResponse.Grade(
                        grade.name(),
                        Stage.of(grade),
                        grade.label(),
                        new BigDecimal(AmmoniaLevel.valueOf(grade.name()).thresholdPpm())))
                .toList();

        return ThresholdResponse.SensorThreshold.grade(display.name(), display.unitSymbol(), grades);
    }

    /**
     * 표시 자리수를 센서마다 고정한다.
     *
     * <p>도감은 {@code DECIMAL(5,2)} 이고 센서값은 {@code DECIMAL(10,4)} 라 스케일이 다르다.
     * 그대로 내보내면 임계는 {@code 24.00} 인데 실측은 {@code 26.5} 로 나와 자리수가 어긋난다.
     * 목록 응답의 {@code value} 와 같은 규칙을 쓴다.
     */
    private BigDecimal scaled(BigDecimal value, int scale) {
        return value == null ? null : value.setScale(scale, RoundingMode.HALF_UP);
    }
}
