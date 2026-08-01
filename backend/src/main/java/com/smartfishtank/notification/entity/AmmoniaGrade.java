package com.smartfishtank.notification.entity;

/**
 * 암모니아 위험 단계. 푸시 payload 의 {@code data.grade}.
 *
 * <p><b>암모니아는 범위가 아니라 등급이다.</b> 다른 센서처럼 {@code thresholdMin/Max} 로
 * 표현할 수 없어 이 축을 따로 둔다 — HW 가 Ammonia Alert 시약의 <b>반응 색상</b>을 RGB 로
 * 읽어 단계를 판정하기 때문이다(HW-FR-003). 연속적인 수치 측정이 아니다.
 *
 * <p>값 이름은 <b>내가 정한 것이 아니다.</b> 팀이 이미 확정해둔 계약을 그대로 쓴다:
 * <pre>
 * V1__init.sql:126        status: AMMONIA=SAFE/ALERT/ALARM/TOXIC
 * 요구사항_명세서 HW-FR-003  SAFE·ALERT·ALARM·TOXIC 단계를 반복 판정
 * </pre>
 *
 * <p>{@code ppmRef} 는 여기 넣지 않고 호출자가 넘긴다. 시약 제품과 로트에 따라 단계별
 * 기준 농도가 다르고, 그 값은 HW/AI 가 아는 것이라 백엔드 상수로 굳히면 거짓이 된다.
 */
public enum AmmoniaGrade {

    /** 안전 */
    SAFE("안전", 0),

    /** 주의 — 지켜봐야 한다 */
    ALERT("주의", 1),

    /** 경고 — 환수를 준비해야 한다 */
    ALARM("경고", 2),

    /** 위험 — 즉시 환수 */
    TOXIC("위험", 3);

    private final String label;
    private final int level;

    AmmoniaGrade(String label, int level) {
        this.label = label;
        this.level = level;
    }

    /** 사용자에게 보여줄 한국어 단계명. 코드값({@code ALARM})을 그대로 노출하지 않기 위해 있다. */
    public String label() {
        return label;
    }

    /**
     * 단계의 크기. 등급끼리 비교하고 payload 의 {@code data.value} 로 내보낸다.
     *
     * <p>{@code ordinal()} 을 쓰지 않는 이유 — 상수 선언 <b>순서</b>에 의미가 붙어버려서,
     * 나중에 중간에 단계를 하나 끼워 넣으면 이미 나간 알림들의 숫자 의미가 조용히 바뀐다.
     */
    public int level() {
        return level;
    }

    /** 알림을 보낼 단계인지. {@code SAFE} 는 이상치가 아니다. */
    public boolean isAbnormal() {
        return this != SAFE;
    }

    /**
     * 이 단계에 맞는 심각도. 등급 축을 심각도 축으로 옮기는 유일한 지점이다.
     *
     * <p>{@code ALERT} 를 {@code WARNING} 으로, {@code ALARM} 이상을 {@code CRITICAL} 로
     * 본다. 암모니아는 어류에게 치명적이고 되돌리는 데 시간이 걸려, 경고 단계에서 이미
     * 즉시 조치가 필요하다고 판단했다.
     */
    public Severity severity() {
        return switch (this) {
            case SAFE -> Severity.INFO;
            case ALERT -> Severity.WARNING;
            case ALARM, TOXIC -> Severity.CRITICAL;
        };
    }
}
