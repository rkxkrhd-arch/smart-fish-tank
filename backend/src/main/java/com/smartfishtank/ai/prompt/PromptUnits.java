package com.smartfishtank.ai.prompt;

import com.smartfishtank.notification.entity.SensorType;
import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * 프롬프트에 실을 숫자와 단위의 표기 규칙. <b>순수 함수만 있다.</b>
 *
 * <h2>🔴 염도는 {@code ppt} 로 적는다 — {@code psu} 도 SG 도 아니다 (2026-08-03 관제탑 확정)</h2>
 *
 * 값 자체는 이미 ppt 다. 저장·계산의 정본이 ppt 이기 때문이고 근거는
 * {@code sensor/domain/SalinityUnits.java} 에 있다 — SG 로 저장하면 도감 범위(ppt)와 축이 달라
 * {@code ThresholdBand.classify} 가 영원히 {@code CRITICAL} 을 돌려준다.
 *
 * <p>그런데 {@code notification SensorType.SALINITY.unitSymbol()} 은 {@code "psu"} 다.
 * 푸시 문구용 표시 기호라 그 자리에서는 맞지만, <b>여기서 그대로 쓰면 안 된다.</b>
 * 프롬프트는 사람이 읽는 문장이 아니라 <b>모델의 입력</b>이고, 모델은 단위 이름으로 값의 축을
 * 판단한다. {@code psu} 와 {@code ppt} 는 수치가 사실상 같아 결과가 <b>조용히</b> 그럴듯하게
 * 나오므로, 틀려도 티가 나지 않는다. 그래서 정본 단위를 명시적으로 덮어쓴다.
 *
 * <p>단위가 없는 값(pH·암모니아)은 <b>빈 문자열</b>이다. {@code null} 을 쓰면 문장을 만들 때
 * {@code "8.1null"} 이 된다.
 */
public final class PromptUnits {

    /** 염도의 정본 단위. {@code SensorType.unitSymbol()} 의 {@code "psu"} 를 덮어쓴다. */
    public static final String SALINITY_UNIT = "ppt";

    private PromptUnits() {
    }

    /**
     * 프롬프트에 적을 단위.
     *
     * @param sensorType {@code null} 이면 센서와 무관한 알림이다. 빈 문자열을 돌려준다
     */
    public static String unitOf(SensorType sensorType) {
        if (sensorType == null) {
            return "";
        }
        return sensorType == SensorType.SALINITY ? SALINITY_UNIT : sensorType.unitSymbol();
    }

    /** 사람이 읽는 센서 이름({@code "수온"}). {@code null} 이면 빈 문자열이다. */
    public static String labelOf(SensorType sensorType) {
        return sensorType == null ? "" : sensorType.label();
    }

    /**
     * 센서별로 자리수를 고정한다.
     *
     * <p>{@code DECIMAL(10,4)} 를 그대로 문자열로 만들면 {@code "26.5000"} 이 된다.
     * 모델은 자리수를 <b>정밀도의 근거</b>로 읽어서, 그대로 두면 "0.0001 ℃ 단위로 관리되고
     * 있다" 는 식의 없는 이야기를 만든다.
     *
     * @return 값이 {@code null} 이면 {@code null}. 호출부가 "값 없음" 을 문장에서 빼도록 한다
     */
    public static String number(BigDecimal value, SensorType sensorType) {
        if (value == null) {
            return null;
        }
        int scale = sensorType == null ? 2 : sensorType.scale();
        return value.setScale(scale, RoundingMode.HALF_UP).toPlainString();
    }

    /** 자리수 기준이 되는 센서가 없을 때. 도감 범위처럼 센서에 매이지 않은 값에 쓴다. */
    public static String number(BigDecimal value, int scale) {
        return value == null ? null : value.setScale(scale, RoundingMode.HALF_UP).toPlainString();
    }

    /** {@code "26.8 ℃"}. 단위가 없으면 값만. 값이 없으면 {@code "알 수 없음"}. */
    public static String withUnit(String value, String unit) {
        if (value == null || value.isBlank()) {
            return "알 수 없음";
        }
        return unit == null || unit.isBlank() ? value : value + " " + unit;
    }
}
