package com.smartfishtank.notification.entity;

/**
 * 문구에 쓰이는 단계 이름. {@code "수온 상승 주의"} 의 <b>주의</b> 가 이것이다.
 *
 * <h2>왜 {@code alert.domain.Stage} 를 그냥 쓰지 않는가</h2>
 *
 * 방향이 반대라서다. {@code alert} 패키지는 이미 {@code notification} 을 import 하고 있어서,
 * 문구를 만드는 {@link com.smartfishtank.notification.service.AlertMessageFactory} 가
 * {@code alert.domain.Stage} 를 받으면 <b>패키지 순환</b>이 된다.
 *
 * <p>그래서 단계라는 <b>어휘만</b> 이쪽에 두고, 판정 결과인 {@code Stage} 가
 * {@code Stage.toAlertStage()} 로 이쪽으로 건너온다. 값은 1:1 이고 변환은 한 방향뿐이다.
 *
 * <h2>{@link Severity} 와 무엇이 다른가</h2>
 *
 * {@code Severity} 는 <b>3단계</b>(INFO·WARNING·CRITICAL)라 암모니아의 경고와 위험이 한 칸으로 접힌다.
 * 문구에서는 그 둘을 구별해야 하므로 <b>4단계</b>인 이쪽을 쓴다.
 * 이름이 겹치는 {@code WARNING} 이 양쪽에 있지만 <b>같은 의미가 아니다</b> —
 * 여기의 {@code WARNING} 은 경고(암모니아 3단계 중 가운데)이고,
 * {@code Severity.WARNING} 은 주의에 해당한다.
 *
 * <h2>범위형 센서는 셋만 쓴다</h2>
 *
 * 수온·pH·염분은 {@code NORMAL} · {@code CAUTION} · {@code DANGER} 만 나온다.
 * {@code WARNING}(경고)은 등급이 넷인 암모니아에서만 쓰인다.
 */
public enum AlertStage {

    /** 정상 */
    NORMAL("정상"),

    /** 주의 */
    CAUTION("주의"),

    /** 경고 — 암모니아 전용. 범위형 센서에는 나오지 않는다. */
    WARNING("경고"),

    /** 위험 */
    DANGER("위험");

    private final String label;

    AlertStage(String label) {
        this.label = label;
    }

    /** 문구에 그대로 박히는 이름. 예: {@code "주의"} */
    public String label() {
        return label;
    }

    public boolean isAbnormal() {
        return this != NORMAL;
    }
}
