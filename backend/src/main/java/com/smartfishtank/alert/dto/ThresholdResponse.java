package com.smartfishtank.alert.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.smartfishtank.alert.domain.Stage;
import java.math.BigDecimal;
import java.util.List;

/**
 * {@code GET /api/v1/tanks/{tankId}/thresholds} 응답.
 *
 * <h2>이 API 가 있는 이유</h2>
 *
 * FE 가 임계값을 앱에 하드코딩해 두면 <b>앱 화면과 서버 알림이 어긋난다</b> —
 * 수온 26.5℃ 에서 서버는 주의 알림을 보내는데 앱은 정상이라고 칠한다.
 * 게다가 서버 임계값은 어항에 든 어종의 <b>도감 범위 교집합</b>이라 어종이 바뀌면 값이 바뀌는데
 * 하드코딩은 바뀌지 않는다. 숫자를 한 번 맞추는 것은 절반이고, 서버가 내려주는 것이 답이다.
 *
 * <h2>🔴 임계값이 있는 센서와 값이 들어오는 센서가 어긋나 있다</h2>
 *
 * 임계값은 도감에서 계산하므로 센서 데이터가 없어도 응답한다. 그래서 FE 가 그 값으로 화면을
 * 칠할 때 <b>정작 칠할 실측값이 없는</b> 상황이 생긴다(2026-08-01 운영 실측).
 *
 * <pre>
 * TEMPERATURE   임계값 O · 데이터 O   ← 둘 다 있는 유일한 센서
 * PH · AMMONIA  임계값 O · 데이터 X   기준선만 있고 채울 값이 없다
 * WATER_LEVEL   임계값 X · 데이터 O   값은 있는데 기준이 없다
 * </pre>
 *
 * 응답에 {@code hasData} 같은 필드를 두지 않는다. FE 는 이미 그 신호를 갖고 있고
 * ({@code GET /sensors/latest} 는 <b>행이 있는 센서만</b> 담는다), 임계값은 어종이 바뀔 때만
 * 변하는데 데이터 유무는 5초마다 변해서 <b>한 응답에 담으면 캐시되는 순간 거짓이 된다.</b>
 * 화면 규칙은 "임계값이 있어도 {@code /sensors/latest} 에 그 센서가 없으면 값 자리를 비운다" 다.
 *
 * @param sensors 어종이 없거나 도감 범위가 비어 있으면 <b>빈 배열</b>이다.
 *                오류가 아니라 "판정하지 않는다" 는 정상 상태다
 */
public record ThresholdResponse(Long tankId, List<SensorThreshold> sensors) {

    /**
     * 센서 하나의 기준.
     *
     * @param kind        {@code RANGE}(연속값) 또는 {@code GRADE}(등급형).
     *                    FE 가 <b>필드 존재 여부로 분기하지 않게</b> 하려고 명시한다
     * @param normalMin   정상 구간 하한. 어종들의 도감 범위 교집합이다
     * @param normalMax   정상 구간 상한
     * @param cautionMin  ⚠️ <b>주의 구간은 연속되지 않는다.</b> 주의는
     *                    {@code [cautionMin, normalMin)} 과 {@code (normalMax, cautionMax]}
     *                    <b>두 토막</b>이다. {@code cautionMin ~ cautionMax} 사이에는 정상이 들어 있다.
     *                    그 밖은 위험이다.
     *                    <p>🔴 <b>양끝은 주의에 포함된다.</b> 흰동가리 기준으로
     *                    {@code cautionMax = 27.0} 인데 <b>27.0 은 위험이 아니라 주의</b>이고
     *                    27.01 부터 위험이다. {@code ThresholdBand.classify()} 가
     *                    {@code value <= warnMax} 로 판정하기 때문이다.
     *                    (FE 요청서에 "27.0 부터 위험" 이라고 적혔던 것은 <b>오기</b>이며
     *                    2026-08-02 코드가 맞는 것으로 정정됐다. 비교식은 바꾸지 않는다.)
     * @param cautionMax  위 설명과 같다. 내부 이름은 {@code warnMin/warnMax} 인데 그대로 쓰지 않는다 —
     *                    {@code stage} 축에 {@code WARNING} 이 따로 있어(암모니아 전용) 오해를 부른다
     * @param grades      등급형({@code AMMONIA})만 채운다. 연속값 센서는 {@code null} 이라 응답에서 빠진다
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record SensorThreshold(
            String sensorType,
            String unit,
            String kind,
            BigDecimal normalMin,
            BigDecimal normalMax,
            BigDecimal cautionMin,
            BigDecimal cautionMax,
            List<Grade> grades
    ) {

        /** 연속값 센서. 경계는 <b>정상 쪽에 포함</b>된다 — 26.0 은 정상이고 26.01 부터 주의다. */
        public static SensorThreshold range(String sensorType, String unit,
                                            BigDecimal normalMin, BigDecimal normalMax,
                                            BigDecimal cautionMin, BigDecimal cautionMax) {
            return new SensorThreshold(sensorType, unit, "RANGE",
                    normalMin, normalMax, cautionMin, cautionMax, null);
        }

        /** 등급형 센서. 구간이 아니라 단계 목록이라 min/max 가 없다. */
        public static SensorThreshold grade(String sensorType, String unit, List<Grade> grades) {
            return new SensorThreshold(sensorType, unit, "GRADE", null, null, null, null, grades);
        }
    }

    /**
     * 등급 하나.
     *
     * @param stage        FE 는 이미 {@code stage} 로 색을 정한다. 함께 실어 주면
     *                     {@code grade → stage} 변환표를 앱에 또 만들 필요가 없다
     * @param thresholdPpm 그 등급의 <b>기준</b> 농도지 측정값이 아니다.
     *                     암모니아 센서는 시약의 반응 색을 읽어 등급만 판정한다 — 농도를 재지 않는다
     */
    public record Grade(String grade, Stage stage, String label, BigDecimal thresholdPpm) {
    }
}
