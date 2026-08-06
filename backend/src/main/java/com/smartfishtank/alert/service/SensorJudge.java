package com.smartfishtank.alert.service;

import com.smartfishtank.alert.domain.Judgement;
import com.smartfishtank.alert.domain.Stage;
import com.smartfishtank.alert.domain.ThresholdBand;
import com.smartfishtank.alert.domain.WaterGrade;
import com.smartfishtank.notification.entity.AmmoniaGrade;
import com.smartfishtank.notification.entity.Direction;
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
 * SALINITY          <b>수위와 같은 등급</b>을 쓴다 — 도감 범위로 재지 않는다
 *
 * FRESHWATER_LEVEL  제외 — 보충통이라 어종 기준과 무관하다
 * </pre>
 *
 * <h2>🔴 수위와 염도를 둘 다 알린다 — 다만 등급은 한 곳에서 나온다 (S15P11E205-258)</h2>
 *
 * <p>염도는 측정값이 아니다. {@code 염도 = f(기준 염도, 수위 등급)} 이고 기준 염도는 사용자가
 * 고칠 때만 바뀐다. 그래서 <b>염도 등급이 변하는 순간은 수위 등급이 변하는 순간과 같다</b> —
 * 한 사건에 알림이 두 개 나간다.
 *
 * <p><b>사용자 결정으로 둘 다 남긴다</b>(2026-08-05). 같은 사건이지만 사용자가 알아야 할 것이
 * 둘이다 — <b>수위는 원인, 염도는 결과</b>다. 물이 줄었다는 사실과 그래서 농도가 올라갔다는
 * 사실은 조치가 다르지 않지만 심각성의 근거가 다르다.
 *
 * <pre>
 * 수위   "수위 하락 주의"   물이 줄었어요. 담수를 보충해 주세요.        ← 원인·조치
 * 염도   "염도 상승 주의"   증발로 농도가 높아졌을 수 있어요.           ← 결과
 * </pre>
 *
 * <p>🔴 <b>그래서 등급을 두 곳에서 계산하면 안 된다.</b> 염도를 도감 범위
 * ({@code ThresholdBand})로 재면 이렇게 된다.
 *
 * <pre>
 * 수위 CAUTION 구간의 염도 = 37.3154 ppt
 * 도감 26.60~33.20 · 여유폭 2.0 → 상한 35.20
 *   → 도감으로는 <b>DANGER</b>
 * </pre>
 *
 * <p>같은 순간에 <b>"수위 주의" 와 "염도 위험" 이 동시에 뜬다.</b> 사용자는 어느 쪽을 믿어야
 * 할지 알 수 없고, 실제로는 물이 조금 줄었을 뿐이다. 두 등급을 같은 {@link TankLevelState} 에서
 * 뽑으면 <b>정의상 항상 일치</b>하므로 그 모순이 사라진다.
 *
 * <p>조회 API 와 그래프도 이미 같은 경로를 쓴다({@code SalinityEstimate.of} →
 * {@code TankLevelState.stage()}). 알림만 다른 축을 쓰면 화면과 푸시가 갈라진다.
 *
 * <p>도감 범위를 버리는 것이 아깝지 않은 이유가 하나 더 있다 — {@code marine_species} 44종의
 * 환경 범위가 <b>전부 같아서</b> 교집합에 판별력이 없다(별 티켓). 어종을 바꿔도 염도 등급이
 * 변하지 않는 기준이었다.
 *
 * <p>⚠️ <b>두 알림이 서로를 삼키지 않는다.</b> {@code NotificationDeduplicator} 의 억제 키가
 * {@code tankId:NotificationType:SensorType} 이라 {@code WATER_LEVEL} 과 {@code SALINITY} 가
 * 다른 키를 갖는다. {@code PushType} 도 둘을 접지 않아 알림 설정과 배달 행도 각각이다.
 * (검증: {@code AlertPipelineWaterLevelTest})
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
     * 수위 등급 없이 판정한다. <b>염도가 판정되지 않는다</b> — 등급의 출처가 없기 때문이다.
     *
     * <p>염도가 관심사가 아닌 호출자·테스트용이다. 프로덕션 경로({@code AlertPipeline})는
     * 3-인자 쪽을 부른다.
     */
    public Optional<Judgement> judge(SensorReading reading, Map<SensorType, ThresholdBand> bands) {
        return judge(reading, bands, null);
    }

    /**
     * @param bands      {@code SpeciesThresholdResolver} 가 만든 구간표
     * @param levelState 같은 telemetry 가 만든 수위 등급. <b>염도 판정의 유일한 입력이다.</b>
     *                   {@code null} 이면 염도를 판정하지 않는다 — 도감으로 대신 재면
     *                   수위와 다른 등급이 나와 화면·푸시가 갈라진다(클래스 javadoc).
     *                   염도 행이 있으면 수위 행도 반드시 있으므로(둘의 생성 조건이 같다)
     *                   프로덕션에서 {@code null} 은 페이로드가 어긋났다는 신호다
     * @return 판정 대상이 아니거나 판정 근거가 없으면 {@code Optional.empty()}
     */
    public Optional<Judgement> judge(SensorReading reading, Map<SensorType, ThresholdBand> bands,
                                     TankLevelState levelState) {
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
            return judgeSalinity(reading, levelState);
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
     * 염도는 <b>수위 등급을 그대로 쓴다.</b> 도감 범위로 재지 않는다.
     *
     * <p>이유 전문은 클래스 javadoc 에 있다. 요지는 도감으로 재면 수위 {@code CAUTION} 구간의
     * 염도가 {@code DANGER} 로 나와 <b>같은 순간에 두 등급이 동시에 뜬다</b>는 것이다.
     *
     * <p>수위와 다른 점이 둘이다.
     *
     * <pre>
     * measuredValue   싣는다 — ppt 는 실제 산출된 값이다(수위는 등급 코드라 비운다)
     * direction       이상이면 언제나 ABOVE — 물이 줄면 소금이 남아 염도는 <b>올라가기만</b> 한다
     * </pre>
     *
     * <p>{@code direction} 을 상태에서 유도하는 것이 핵심이다. {@code band.directionOf} 를 쓰면
     * 도감 축으로 되돌아가고, 기준 염도가 도감 상한보다 높은 어항에서는 <b>물이 줄었는데
     * "하락" 이라고 말한다.</b>
     *
     * @return {@code levelState} 가 없으면 {@code Optional.empty()} — 판정 근거가 없다
     */
    private Optional<Judgement> judgeSalinity(SensorReading reading, TankLevelState levelState) {
        if (levelState == null) {
            log.warn("[alert] 염도 판정 근거가 없다 — 같은 telemetry 의 WATER_LEVEL 행이 없다. "
                    + "도감으로 대신 재지 않는다(수위와 등급이 갈라진다)");
            return Optional.empty();
        }

        return Optional.of(Judgement.builder()
                .sensorType(SensorType.SALINITY)
                .grade(levelState.name())     // 전이 축. 수위와 같은 값이라 두 알림이 함께 움직인다
                .abnormal(levelState.abnormal())
                .severity(levelState.grade().severity())
                .stage(levelState.stage())
                // 증발은 한 방향이다. 물이 줄면 농도가 올라간다 — 반대는 없다.
                .direction(levelState.abnormal() ? Direction.ABOVE : null)
                .measuredValue(reading.getValue())   // ppt. 실제 산출값이라 싣는다
                .measuredAt(reading.getMeasuredAt())
                .band(null)                   // 도감으로 재지 않는다는 사실이 여기에 남는다
                .build());
    }

    /**
     * 수위는 접점 조합이 이미 등급이다. <b>도감도 여유폭도 쓰지 않는다.</b>
     *
     * <p>{@code value} 에 저장된 등급 코드를 {@link TankLevelState} 로 되돌린다 —
     * 그 왕복이 이 판정의 유일한 입력이고, 인코딩의 정본은 그 enum 이다.
     *
     * <p>{@code measuredValue}·{@code band} 를 비운다 — 등급 코드를 값으로 내보내면
     * "지난주 평균 수위 1.4" 가 생기고, 도감에 수위 범위가 없다.
     *
     * <p>{@code direction} 은 이상일 때 <b>{@code BELOW} 로 고정</b>한다. 수위는 줄어드는
     * 방향만 존재하지만(넘침 접점도, 배수 경로도 없다) 그 고정값이 문구를 만든다 —
     * {@code "수위 하락 주의"} 가 {@code "수위 주의"} 보다 무슨 일인지 정확히 말하고,
     * 염도의 {@code "염도 상승 주의"} 와 나란히 놓으면 <b>원인과 결과가 한 쌍으로 읽힌다.</b>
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
                .direction(state.abnormal() ? Direction.BELOW : null)   // 수위는 내려가기만 한다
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
