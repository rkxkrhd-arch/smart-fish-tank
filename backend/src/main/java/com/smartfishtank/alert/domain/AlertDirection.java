package com.smartfishtank.alert.domain;

import com.smartfishtank.notification.entity.Direction;

/**
 * 임계를 어느 쪽으로 벗어났나. {@code alert.direction} 이자 푸시 payload 의
 * {@code data.direction} — <b>FE 계약값이다.</b>
 *
 * <h2>왜 {@link Direction} 을 그대로 안 쓰나</h2>
 *
 * 백엔드 내부 어휘는 {@code ABOVE}/{@code BELOW} 이고 FE 계약은 {@code UP}/{@code DOWN} 이다.
 * 내부 값을 그대로 내보내면 계약이 구현 어휘에 묶여, 나중에 내부 이름을 바꾸는 순간
 * <b>앱의 분기가 조용히 실패한다.</b> 변환 지점을 하나 두어 그 결합을 끊는다.
 *
 * <p>DB 컬럼과 payload 가 같은 어휘를 쓴다. 그래야 FE 가 푸시와 목록 조회({@code -189})를
 * 하나의 분기로 다룬다 — 두 경로가 다른 문자열을 주면 그 자체가 분기 하나다.
 *
 * <p>방향이 의미 없는 알림(암모니아 단계 · 기기 연결 · 급여)에는 값을 넣지 않는다.
 * {@code Direction} 에 {@code FAULT} 같은 값을 섞지 않는 것과 같은 이유다.
 */
public enum AlertDirection {

    /** 상한을 넘었다 */
    UP,

    /** 하한 아래로 떨어졌다 */
    DOWN;

    /** @param direction {@code null} 이면 {@code null} — 방향이 없는 알림이다 */
    public static AlertDirection of(Direction direction) {
        if (direction == null) {
            return null;
        }
        return switch (direction) {
            case ABOVE -> UP;
            case BELOW -> DOWN;
        };
    }

    /**
     * 내부 어휘로 되돌린다. 저장된 계약값으로 <b>문구를 다시 만들 때</b> 쓴다
     * ({@code AlertMessageFactory} 가 내부 어휘를 받기 때문이다).
     *
     * <p>{@link #of} 와 정확히 역이고 두 값뿐이라 손실이 없다.
     * 여기에 두는 이유는 이 enum 이 이미 {@link Direction} 을 알고 있어서다 —
     * 다른 곳에 두면 두 어휘를 아는 지점이 하나 더 늘어난다.
     */
    public Direction toDirection() {
        return this == UP ? Direction.ABOVE : Direction.BELOW;
    }
}
