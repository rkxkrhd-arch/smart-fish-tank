package com.smartfishtank.notification.service;

import com.smartfishtank.notification.dto.AlertMessage;
import com.smartfishtank.notification.entity.AmmoniaGrade;
import com.smartfishtank.notification.entity.Direction;
import com.smartfishtank.notification.entity.SensorType;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * 센서 경보를 <b>사용자가 읽는 한국어 문장</b>으로 바꾼다.
 *
 * <h2>이 클래스는 순수 함수만 담는다</h2>
 *
 * DB · MQTT · Redis · 이상치 판정 로직에 <b>전혀 의존하지 않는다.</b> 입력이 같으면 출력이
 * 항상 같아서 단위 테스트로 전부 고정할 수 있고, 판정 도메인(Epic {@code -19})이 완성되면
 * 호출 한 줄만 붙이면 된다. 그래서 판정이 없는 지금 병렬로 만들 수 있었다.
 *
 * <p>스프링 빈이 아니라 {@code static} 유틸인 이유 — 상태도 의존성도 없어서 주입할 것이
 * 없고, 호출하는 쪽(판정 도메인)이 mock 없이 그냥 쓸 수 있어야 편하다.
 *
 * <h2>문장 규칙</h2>
 *
 * <ul>
 *   <li><b>코드값을 노출하지 않는다.</b> {@code SENSOR_ABNORMAL} · {@code ALARM} 이 아니라
 *       "수온이 높습니다" · "경고" 로 쓴다. 알림은 개발자가 아니라 사용자가 읽는다.</li>
 *   <li><b>기준을 함께 보여준다.</b> "29.3℃" 만 주면 사용자는 그게 왜 문제인지 알 수 없다.
 *       "권장 24.0~27.0℃" 를 붙여야 판단 근거가 된다.</li>
 *   <li><b>무엇을 해야 하는지 한 줄 넣는다.</b> 사용자가 알림을 받고 할 수 있는 행동이
 *       없으면 알림은 불안만 남긴다.</li>
 *   <li><b>확인할 수 없는 것은 쓰지 않는다.</b> "쿨링팬을 가동해 수온을 낮췄습니다" 처럼
 *       HW 자동 조치를 단정하는 문장은 넣지 않는다 — 액추에이터 상태를 실어올
 *       {@code state} 토픽이 EC2 ACL 에 없어(2026-07-30 실측) 사실 확인이 불가능하다.
 *       그래서 힌트는 모두 "확인해 주세요" 처럼 <b>사용자에게 권하는</b> 형태다.</li>
 * </ul>
 */
public final class AlertMessageFactory {

    private AlertMessageFactory() {
    }

    /**
     * 범위형 센서가 임계를 벗어났을 때. {@code TEMPERATURE} · {@code PH} ·
     * {@code WATER_LEVEL} · {@code SALINITY} · {@code FRESHWATER_LEVEL} 이 여기 해당한다.
     *
     * <p>{@code AMMONIA} 는 범위가 아니라 등급이라 {@link #ammonia} 를 쓴다.
     *
     * @param thresholdMin 하한. 한쪽만 있는 센서(보충수 잔량 등)는 {@code null} 가능
     * @param thresholdMax 상한. {@code null} 가능
     */
    public static AlertMessage range(SensorType sensorType,
                                     BigDecimal value,
                                     BigDecimal thresholdMin,
                                     BigDecimal thresholdMax,
                                     Direction direction) {
        Objects.requireNonNull(sensorType, "sensorType");
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(direction, "direction");

        StringBuilder body = new StringBuilder(measurement(sensorType, value));

        String range = range(sensorType, thresholdMin, thresholdMax);
        if (range != null) {
            body.append(" · ").append(range);
        }

        String hint = hint(sensorType, direction);
        if (hint != null) {
            body.append(" · ").append(hint);
        }

        return new AlertMessage(rangeTitle(sensorType, direction), body.toString());
    }

    // ================================================================ 제목 (S15P11E205-189)
    //
    // 아래 넷은 원래 이 클래스 안에만 있던 문구 조각이다. 공개하는 이유는
    // 알림 목록 API 가 같은 제목을 다시 만들어야 하기 때문이다 —
    // alert 테이블에 title 컬럼이 없다(본문만 message 에 저장된다).
    //
    // 🔴 목록 쪽에 제목 규칙을 따로 두지 않는다. 두 벌이 되는 순간 한쪽만 고쳐지는 날이 오고,
    //    그러면 같은 사건인데 푸시와 목록의 문구가 달라진다.
    //    발송 경로(range·recovered·ammonia·fault)도 이 넷을 호출하므로 코드가 한 벌이다.
    //
    // 인자를 SensorType·Direction·AmmoniaGrade 로 잡은 것은 의도된 것이다.
    // alert.domain.Stage 를 받으면 notification → alert 방향 의존이 생겨 패키지 순환이 된다
    // (alert 는 이미 notification 을 import 한다). 저장된 stage 로 넷 중 하나를 고르는 일은
    // alert 패키지의 AlertTitleResolver 가 한다.

    /** 범위를 벗어났을 때의 제목. 예: {@code "수온이 높습니다"} */
    public static String rangeTitle(SensorType sensorType, Direction direction) {
        // 보충수는 "높다"가 의미 없는 센서다. 부족한 쪽만 자연스러운 문장을 따로 쓴다.
        if (sensorType == SensorType.FRESHWATER_LEVEL && direction == Direction.BELOW) {
            return "보충수가 부족합니다";
        }
        return sensorType.subject() + (direction == Direction.ABOVE ? " 높습니다" : " 낮습니다");
    }

    /** 정상으로 돌아왔을 때의 제목. 예: {@code "수온이 정상으로 돌아왔습니다"} */
    public static String recoveredTitle(SensorType sensorType) {
        return sensorType.subject() + " 정상으로 돌아왔습니다";
    }

    /**
     * 암모니아 제목. 예: {@code "암모니아 경고"}
     *
     * <p>{@link AmmoniaGrade#SAFE} 는 회복이라 {@link #recoveredTitle} 과 같은 문장이 된다 —
     * 암모니아는 "정상" 이 별도 상태가 아니라 등급 하나이기 때문이다.
     */
    public static String ammoniaTitle(AmmoniaGrade grade) {
        return grade.isAbnormal()
                ? SensorType.AMMONIA.label() + " " + grade.label()
                : recoveredTitle(SensorType.AMMONIA);
    }

    /** 센서 고장·미수신의 제목. 예: {@code "수온 센서를 확인해 주세요"} */
    public static String faultTitle(SensorType sensorType) {
        return sensorType.label() + " 센서를 확인해 주세요";
    }

    /**
     * 암모니아. 등급이 유일한 정보이고 {@code thresholdMin/Max} 가 없다.
     *
     * <p>{@link AmmoniaGrade#SAFE} 를 넘기면 <b>회복 문장</b>이 나온다. 이상과 회복을 한
     * 메서드로 묶은 이유는 암모니아에서 "정상"이 별도 상태가 아니라 등급 하나이기 때문이다.
     *
     * @param ppmRef 해당 등급의 기준 농도(ppm). 시약 제품마다 달라 우리가 모르면 {@code null}
     */
    public static AlertMessage ammonia(AmmoniaGrade grade, BigDecimal ppmRef) {
        Objects.requireNonNull(grade, "grade");

        if (!grade.isAbnormal()) {
            return new AlertMessage(
                    ammoniaTitle(grade),
                    ppmRef == null ? "안전 단계입니다" : "현재 약 " + ppm(ppmRef) + "ppm · 안전 단계입니다");
        }

        // 등급 이상은 즉시성이 다르다 — ALERT 는 준비, ALARM 이상은 지금 해야 한다.
        String hint = grade == AmmoniaGrade.ALERT ? "환수를 준비해 주세요" : "즉시 환수가 필요합니다";

        String detail = ppmRef == null
                ? grade.label() + " 단계"
                : "약 " + ppm(ppmRef) + "ppm";

        return new AlertMessage(ammoniaTitle(grade), detail + " · " + hint);
    }

    /**
     * 이상 → 정상 전이. 이 문장은 <b>센서값 자체로 확인되므로 지금도 정직하게 보낼 수 있다.</b>
     *
     * <p>다만 "무엇이 되돌렸는지"는 넣지 않는다. 자동제어 주체가 HW 인데 그 결과를 백엔드가
     * 받을 경로가 아직 없어, 조치 주체를 쓰면 추측이 된다.
     */
    public static AlertMessage recovered(SensorType sensorType, BigDecimal value) {
        Objects.requireNonNull(sensorType, "sensorType");
        Objects.requireNonNull(value, "value");

        return new AlertMessage(
                recoveredTitle(sensorType),
                "현재 " + measurement(sensorType, value));
    }

    /**
     * 센서 고장 · 값 미수신.
     *
     * <p>범위를 벗어난 것과 값을 믿을 수 없는 것은 <b>사용자가 할 행동이 다르다</b> —
     * 앞은 어항을 손보는 것이고 뒤는 기기를 손보는 것이다. 그래서 문장도 기기를 가리킨다.
     */
    public static AlertMessage fault(SensorType sensorType) {
        Objects.requireNonNull(sensorType, "sensorType");

        return new AlertMessage(
                faultTitle(sensorType),
                "값이 들어오지 않습니다 · 기기 연결과 전원을 확인해 주세요");
    }

    // ---------------------------------------------------------------- 내부

    /**
     * 실측값 표시. 단위 기호가 없는 센서(pH)는 숫자만 남아 뜻이 사라지므로 이름을 앞에 붙인다.
     *
     * <pre>
     * TEMPERATURE 29.3  →  "29.3℃"
     * PH          8.4   →  "pH 8.4"
     * </pre>
     */
    private static String measurement(SensorType sensorType, BigDecimal value) {
        String num = num(value, sensorType.scale());
        return sensorType.unitSymbol().isEmpty()
                ? sensorType.label() + " " + num
                : num + sensorType.unitSymbol();
    }

    /** 판단 근거. 한쪽만 있는 임계도 문장이 되도록 세 갈래로 쓴다. 둘 다 없으면 {@code null}. */
    private static String range(SensorType sensorType, BigDecimal min, BigDecimal max) {
        String unit = sensorType.unitSymbol();
        int scale = sensorType.scale();

        if (min != null && max != null) {
            return "권장 " + num(min, scale) + "~" + num(max, scale) + unit;
        }
        if (min != null) {
            return "권장 " + num(min, scale) + unit + " 이상";
        }
        if (max != null) {
            return "권장 " + num(max, scale) + unit + " 이하";
        }
        return null;
    }

    /** 사용자가 할 수 있는 행동. 우리가 권할 근거가 없으면 {@code null} 을 돌려 문장에서 뺀다. */
    private static String hint(SensorType sensorType, Direction direction) {
        boolean above = direction == Direction.ABOVE;
        return switch (sensorType) {
            case TEMPERATURE -> above ? "쿨러와 환기를 확인해 주세요" : "히터를 확인해 주세요";
            case PH -> "환수를 고려해 주세요";
            case WATER_LEVEL -> above ? "배수를 확인해 주세요" : "물 보충이 필요합니다";
            case SALINITY -> above ? "담수를 보충해 주세요" : "염분을 보충해 주세요";
            // 보충통이 넘치는 상황에 우리가 권할 행동이 없다. 빈 문구를 억지로 만들지 않는다.
            case FRESHWATER_LEVEL -> above ? null : "보충통을 채워 주세요";
            // 등급형이라 range() 를 타지 않는다. 힌트는 ammonia() 가 등급으로 직접 고른다.
            case AMMONIA -> null;
        };
    }

    /**
     * 센서별 소수점으로 고정한다.
     *
     * <p>{@code sensor_reading.value} 는 {@code DECIMAL(10,4)} 라 그대로 쓰면
     * "29.3000℃" 가 된다. {@code stripTrailingZeros()} 로 지우면 이번엔 임계가
     * "24~27" 로 나와 실측값 "29.3" 과 자리수가 어긋난다. 센서마다 의미 있는 정밀도로
     * <b>고정</b>하는 쪽이 읽기 좋다.
     */
    private static String num(BigDecimal value, int scale) {
        return value.setScale(scale, RoundingMode.HALF_UP).toPlainString();
    }

    /** ppm 은 센서별 고정 자리수가 없어(0.02 ~ 8.0) 유효 숫자를 살린다. */
    private static String ppm(BigDecimal value) {
        BigDecimal stripped = value.stripTrailingZeros();
        // scale 이 음수면 toPlainString() 이 "2E+1" 대신 "20" 을 주도록 0 으로 올린다.
        return (stripped.scale() < 0 ? stripped.setScale(0) : stripped).toPlainString();
    }
}
