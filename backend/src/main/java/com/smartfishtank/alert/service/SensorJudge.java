package com.smartfishtank.alert.service;

import com.smartfishtank.alert.domain.Judgement;
import com.smartfishtank.alert.domain.Stage;
import com.smartfishtank.alert.domain.ThresholdBand;
import com.smartfishtank.alert.domain.WaterGrade;
import com.smartfishtank.notification.entity.AmmoniaGrade;
import com.smartfishtank.sensor.entity.AmmoniaLevel;
import com.smartfishtank.sensor.entity.SensorReading;
import com.smartfishtank.sensor.entity.SensorType;
import java.util.Map;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 센서값 하나 → 등급. <b>순수 함수다</b> — DB·Redis·시계를 건드리지 않는다.
 *
 * <p>그래서 전이 판정(Redis)과 발송(FCM)을 전부 빼고 <b>판정 규칙만</b> 단위 테스트할 수 있다.
 * 이 클래스가 틀리면 나머지가 아무리 맞아도 잘못된 알림이 나간다.
 *
 * <h2>판정 대상은 4종이다</h2>
 *
 * <pre>
 * TEMPERATURE       도감 교집합 ± 여유폭
 * PH                도감 교집합 ± 여유폭
 * SALINITY          도감 교집합 ± 여유폭 — 단위는 ppt 다 (2026-08-03 · S15P11E205-234)
 * AMMONIA           단계 그대로 (도감에 범위가 없다)
 *
 * WATER_LEVEL       제외 — 도감에 범위가 없고, 값이 연속값이 아니라 상태 코드(0/1/2/9)라
 *                          ±여유폭 개념이 성립하지 않는다
 * FRESHWATER_LEVEL  제외 — 보충통이라 어종 기준과 무관하다
 * </pre>
 *
 * <h2>염도는 값의 출처만 다르고 판정 규칙은 같다</h2>
 *
 * <p>염분 센서가 없다. {@code TelemetryPayload} 에도 필드가 없다. 그래서 이 값은 수위 접점
 * 두 개에서 증발 보존으로 역산한 <b>추정치</b>다({@code sensor.domain.SalinityCalculator}).
 * 이 클래스는 그 사실을 알 필요가 없다 — 여기 도착하는 시점에는 다른 연속값과 똑같은
 * {@code SensorReading} 이다. 파생이라는 사실은 행의 {@code status='ESTIMATED'} 에 남는다.
 *
 * <p>🔴 <b>{@code value} 는 반드시 ppt 여야 한다.</b> 구간이 {@code marine_species} 에서
 * 오고 그건 ppt(26.60~33.20)인데 값이 SG(1.023)면 {@code classify} 가 <b>예외도 로그도 없이
 * 영원히 {@code CRITICAL} + {@code BELOW}</b> 를 돌려준다. SG 변환은 FE 경계에서만 한다.
 *
 * <p>접점이 두 개라 관측 가능한 값이 셋뿐이다. 그래서 <b>5구간 중 최대 3개까지만 점등된다</b> —
 * 계약 위반이 아니라 희소 도달이다.
 *
 * <h2>{@code null} 은 여기 도달하지 않는다</h2>
 *
 * {@code TelemetryMapper} 가 센서값이 {@code null} 이면 <b>행 자체를 만들지 않는다.</b>
 * 그래서 판정에 {@code TelemetryPayload} 가 아니라 {@code List<SensorReading>} 을 넘긴다 —
 * payload 를 넘기면 그 방어를 두 벌로 만들게 되고, 두 벌이 되는 순간 한쪽만 고치는 사고가 난다.
 */
@Slf4j
@Component
public class SensorJudge {

    /**
     * @param bands {@code SpeciesThresholdResolver} 가 만든 구간표
     * @return 판정 대상이 아니거나 구간이 없으면 {@code Optional.empty()}
     */
    public Optional<Judgement> judge(SensorReading reading, Map<SensorType, ThresholdBand> bands) {
        SensorType sensorType = reading.getSensorType();
        if (sensorType == null) {
            return Optional.empty();
        }

        if (sensorType == SensorType.AMMONIA) {
            return judgeAmmonia(reading);
        }

        ThresholdBand band = bands.get(sensorType);
        if (band == null) {
            return Optional.empty();   // 판정 대상이 아니거나 도감 범위가 없다
        }
        return judgeRange(reading, sensorType, band);
    }

    private Optional<Judgement> judgeRange(SensorReading reading, SensorType sensorType, ThresholdBand band) {
        WaterGrade grade = band.classify(reading.getValue());

        return Optional.of(Judgement.builder()
                .sensorType(sensorType)
                .grade(grade.name())
                .abnormal(grade.abnormal())
                .severity(grade.severity())
                // 연속값은 3 → 3 매핑이라 stage 로 옮겨도 잃는 정보가 없다.
                .stage(Stage.of(grade))
                // 정상값에 방향은 의미가 없다. 회복 문구는 방향을 쓰지 않는다.
                .direction(grade.abnormal() ? band.directionOf(reading.getValue()) : null)
                .measuredValue(reading.getValue())
                .measuredAt(reading.getMeasuredAt())
                .band(band)
                .build());
    }

    /**
     * 암모니아는 연속값이 아니라 단계다.
     *
     * <h2>등급을 4단계 그대로 들고 다니는 이유</h2>
     *
     * {@code Severity} 는 3값이라 {@code ALARM} 과 {@code TOXIC} 이 둘 다 {@code CRITICAL} 로 접힌다.
     * 전이 판정을 {@code Severity} 로 하면 <b>{@code ALARM → TOXIC} 악화가 "변화 없음" 으로 보여
     * 알림이 사라진다.</b> 그래서 {@code grade} 에는 4단계 이름을 그대로 넣는다.
     *
     * <h2>매핑 근거</h2>
     *
     * <pre>
     * SAFE   0.02ppm   정상
     * ALERT  0.05ppm   WARNING    환수를 준비
     * ALARM  0.2 ppm   CRITICAL   즉시 환수  ← 여기부터 만성 독성 구간이다
     * TOXIC  0.5 ppm   CRITICAL   즉시 환수
     * </pre>
     *
     * {@code ALARM} 을 이미 {@code CRITICAL} 로 보는 이유는 {@code AmmoniaGrade.severity()} 에
     * 적혀 있다 — 암모니아는 어류에게 치명적이고 되돌리는 데 시간이 걸려, 경고 단계에서
     * 이미 즉시 조치가 필요하다. 농도 기준값은 {@code AmmoniaLevel} 이 들고 있다.
     *
     * <p>{@code measuredValue} 를 채우지 않는다. {@code sensor_reading.value} 에 들어 있는 것은
     * 서수(0~3)라 그걸 값으로 내보내면 "지난주 평균 2.0" 같은 물리적으로 무의미한 집계가
     * 만들어진다. 등급 정보는 {@code severity} 와 {@code message} 가 들고 있다.
     */
    private Optional<Judgement> judgeAmmonia(SensorReading reading) {
        // TelemetryMapper 가 status 칸에 등급 이름을 넣어 둔다. value 는 서수라 쓰지 않는다.
        Optional<AmmoniaLevel> parsed = AmmoniaLevel.parse(reading.getStatus());
        if (parsed.isEmpty()) {
            log.warn("[alert] 알 수 없는 암모니아 등급 — 판정하지 않는다: {}", reading.getStatus());
            return Optional.empty();
        }

        AmmoniaLevel level = parsed.get();
        AmmoniaGrade grade = AmmoniaGrade.valueOf(level.name());

        return Optional.of(Judgement.builder()
                .sensorType(SensorType.AMMONIA)
                .grade(level.name())
                .abnormal(level != AmmoniaLevel.SAFE)
                .severity(grade.severity())   // 4 → 3 으로 접힌다. ALARM 과 TOXIC 이 같아진다
                .stage(Stage.of(grade))       // 4 → 4. 여기서만 두 단계가 구별돼 살아남는다
                .direction(null)              // 높낮이가 아니라 단계다
                .measuredValue(null)          // 위 설명 참조
                .measuredAt(reading.getMeasuredAt())
                .band(null)
                .build());
    }
}
