package com.smartfishtank.alert.service;

import com.smartfishtank.alert.domain.Judgement;
import com.smartfishtank.alert.domain.Stage;
import com.smartfishtank.alert.domain.ThresholdBand;
import com.smartfishtank.alert.domain.WaterGrade;
import com.smartfishtank.notification.entity.AmmoniaGrade;
import com.smartfishtank.sensor.domain.TankLevelState;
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
 * AMMONIA           단계 그대로 (도감에 범위가 없다)
 * WATER_LEVEL       접점 조합이 만든 등급 그대로 (도감에 범위가 없다)
 *
 * SALINITY          제외 — 수위에서 파생된 값이라 등급이 수위와 <b>완전히 중복</b>이다.
 *                          아래 "왜 염도가 아니라 수위인가" 참조
 * FRESHWATER_LEVEL  제외 — 보충통이라 어종 기준과 무관하다
 * </pre>
 *
 * <h2>🔴 왜 염도가 아니라 수위인가 (S15P11E205-258)</h2>
 *
 * <p>염도는 측정값이 아니다. {@code 염도 = f(기준 염도, 수위 등급)} 이고 기준 염도는 사용자가
 * 고칠 때만 바뀐다. 즉 <b>염도 등급이 변하는 순간은 수위 등급이 변하는 순간과 정확히 같다</b> —
 * 둘 다 알리면 한 사건에 알림이 두 개 나가고, 정보량은 하나도 늘지 않는다.
 *
 * <p>남길 쪽은 수위다. 근거가 셋이다.
 *
 * <pre>
 * 원인이다        "물이 줄었어요" 가 "염도가 올라갔어요" 보다 할 일을 바로 말한다
 * 항상 있다       염도는 기준 염도가 없으면 행 자체가 안 생긴다(어항 대부분이 그렇다)
 * 축이 단단하다   염도 등급은 도감 범위에서 오는데 44종이 전부 같은 범위라 판별력이 없고,
 *                물리 등급과 어긋난다 — 주의 수위(35.3853 ppt)가 도감으로는 위험으로 나온다
 * </pre>
 *
 * <p>염도는 화면에만 남는다 — 값과 등급을 {@code /sensors/latest} 로 주고 그래프도 그린다.
 * 그 등급도 {@code TankLevelState.stage()} 에서 나오므로 두 카드가 같은 말을 한다.
 *
 * <h2>수위는 도감이 아니라 접점 조합이 등급을 정한다</h2>
 *
 * <p>수위에는 {@code ThresholdBand} 가 없다. 도감에 "이 어종의 적정 수위" 라는 항목이 없고,
 * 값이 연속값이 아니라 <b>접점 두 개가 만드는 등급 코드</b>(0·1·2)라 ±여유폭 개념이 성립하지
 * 않는다. 그래서 암모니아와 같은 모양이 된다 — <b>등급이 값이 아니라 행 자체에 적혀 있다.</b>
 *
 * <pre>
 * 암모니아   status 칸의 등급 이름을 읽는다     SAFE·ALERT·ALARM·TOXIC
 * 수위       value 칸의 등급 코드를 읽는다      0·1·2 → {@link TankLevelState}
 * </pre>
 *
 * <p>{@code measuredValue} 를 채우지 않는 것도 암모니아와 같은 이유다. {@code value} 에 있는
 * 것은 서수라 그걸 값으로 내보내면 <b>"지난주 평균 수위 1.4"</b> 같은 물리적으로 무의미한
 * 집계가 만들어진다. 등급은 {@code grade}·{@code stage}·{@code severity} 가 들고 간다.
 *
 * <h2>🔴 수위의 전이 축은 등급 이름이다 — 값이 아니다</h2>
 *
 * <p>{@code grade} 는 Redis {@code sev} 에 들어가고 {@code AlertPipeline} 은 그 문자열이
 * <b>바뀌었는가</b>만 본다. 수위는 등급이 곧 상태라 {@link TankLevelState} 이름을 그대로 넣으면
 * 축이 하나로 정리된다 — {@code NORMAL} → {@code CAUTION} → {@code DANGER} 로 갈 때마다
 * 정확히 한 번 알림이 나가고, 같은 등급이 100번 반복돼도 더 나가지 않는다.
 *
 * <p>{@code direction} 은 넣지 않는다. 물이 <b>줄어드는 방향만</b> 존재하기 때문이다 —
 * 넘침을 감지하는 접점이 없고({@link TankLevelState}) HW 에 배수 경로도 없다. 방향 칸이 늘
 * 같은 값이면 그건 정보가 아니라 잡음이다.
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
        if (sensorType == SensorType.WATER_LEVEL) {
            return judgeWaterLevel(reading);
        }
        if (sensorType == SensorType.SALINITY) {
            // 수위와 완전히 중복이라 알리지 않는다(클래스 javadoc). 값·등급은 조회 API 로만 나간다.
            return Optional.empty();
        }

        ThresholdBand band = bands.get(sensorType);
        if (band == null) {
            return Optional.empty();   // 판정 대상이 아니거나 도감 범위가 없다
        }
        return judgeRange(reading, sensorType, band);
    }

    private Optional<Judgement> judgeRange(SensorReading reading, SensorType sensorType,
                                           ThresholdBand band) {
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
     * 수위는 접점 조합이 이미 등급이다. <b>도감도 여유폭도 쓰지 않는다.</b>
     *
     * <p>{@code value} 에 저장된 등급 코드를 {@link TankLevelState} 로 되돌린다 —
     * 그 왕복이 이 판정의 유일한 입력이고, 인코딩의 정본은 그 enum 이다.
     *
     * <p>{@code measuredValue}·{@code band}·{@code direction} 을 모두 비우는 이유는 클래스
     * javadoc 에 있다. 요지는 서수를 값으로 내보내면 무의미한 집계가 생기고, 물이 줄어드는
     * 방향만 존재해서 방향 칸이 정보를 갖지 않는다는 것이다.
     *
     * <p>모르는 코드가 오면 판정하지 않는다. 접점 순서를 바로잡기 전에 쌓인 옛 행
     * ({@code 9 = 옛 SENSOR_FAULT})이 여기로 오는데, 그것을 등급으로 지어내면 <b>과거 데이터가
     * 알림을 만든다.</b> {@code AmmoniaLevel.parse} 실패와 같은 처리다.
     */
    private Optional<Judgement> judgeWaterLevel(SensorReading reading) {
        TankLevelState state = TankLevelState.ofLevelCode(reading.getValue());
        if (state == null) {
            log.warn("[alert] 알 수 없는 수위 등급 코드 — 판정하지 않는다: {}", reading.getValue());
            return Optional.empty();
        }

        return Optional.of(Judgement.builder()
                .sensorType(SensorType.WATER_LEVEL)
                .grade(state.name())          // 전이 축. NORMAL·CAUTION·DANGER 세 값이다
                .abnormal(state.abnormal())
                .severity(state.grade().severity())
                .stage(state.stage())         // 3 → 3. 화면 배지와 같은 값이다
                .direction(null)              // 물은 줄어드는 방향만 있다
                .measuredValue(null)          // 등급 코드를 값으로 내보내지 않는다
                .measuredAt(reading.getMeasuredAt())
                .band(null)                   // 도감에 수위 범위가 없다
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
