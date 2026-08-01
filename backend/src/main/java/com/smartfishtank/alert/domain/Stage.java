package com.smartfishtank.alert.domain;

import com.smartfishtank.notification.entity.AmmoniaGrade;

/**
 * 화면 표시 등급. {@code alert.stage} 이자 푸시 payload 의 {@code data.stage} — <b>FE 계약</b>이다.
 *
 * <h2>왜 {@code severity} 로 부족한가</h2>
 *
 * {@code Severity} 는 3값이라 암모니아 {@code ALARM} 과 {@code TOXIC} 이 <b>둘 다 {@code CRITICAL}
 * 로 접힌다.</b> 접히고 나면 되살릴 수 없어 FE 가 "경고" 와 "위험" 을 구별해 보여줄 수 없다.
 *
 * <pre>
 * 수온 · pH · 저수위 · 급여 · 행동   severity 3단계로 충분하다
 *   INFO → NORMAL   WARNING → CAUTION   CRITICAL → DANGER
 *
 * 암모니아만 4단계다
 *   SAFE → NORMAL   ALERT → CAUTION   ALARM → WARNING   TOXIC → DANGER
 * </pre>
 *
 * <p>즉 {@link #WARNING} 은 지금 <b>암모니아 {@code ALARM} 에서만</b> 나온다.
 * {@code Severity.WARNING} 과 이름은 같지만 다른 축이다 —
 * {@code severity} 는 처리 긴급도, {@code stage} 는 화면 표시 등급이다.
 * 두 축이 왜 따로인지 모르는 채 하나로 합치면 암모니아가 다시 3단계로 무너진다.
 */
public enum Stage {

    /** 정상 */
    NORMAL,

    /** 주의 */
    CAUTION,

    /** 경고 — 현재 암모니아 {@code ALARM} 에서만 나온다 */
    WARNING,

    /** 위험 */
    DANGER;

    /** 연속값 센서(수온·pH)의 등급 → 표시 등급. 3 → 3 이라 손실이 없다. */
    public static Stage of(WaterGrade grade) {
        return switch (grade) {
            case NORMAL -> NORMAL;
            case WARNING -> CAUTION;
            case CRITICAL -> DANGER;
        };
    }

    /** 암모니아 단계 → 표시 등급. <b>4 → 4 라 여기서만 손실이 없다.</b> */
    public static Stage of(AmmoniaGrade grade) {
        return switch (grade) {
            case SAFE -> NORMAL;
            case ALERT -> CAUTION;
            case ALARM -> WARNING;
            case TOXIC -> DANGER;
        };
    }
}
