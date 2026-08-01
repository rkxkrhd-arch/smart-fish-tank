package com.smartfishtank.alert.domain;

/**
 * {@code alert.status} ENUM 과 값·순서가 일치한다.
 *
 * <h2>이 축은 "해결" 이 아니라 "읽음" 이다</h2>
 *
 * {@code alert} 행은 <b>사건 하나</b>다 — 등급이 바뀐 그 순간의 기록이지, 진행 중인
 * 문제를 나타내는 살아있는 상태가 아니다. 이상이 이어지는 동안 행이 열려 있는 게 아니라,
 * 전이가 일어날 때마다 새 행이 하나씩 쌓인다.
 *
 * <pre>
 * OPEN          사용자가 아직 확인하지 않았다
 * ACKNOWLEDGED  사용자가 확인했다
 * RESOLVED      (현재 쓰지 않는다)
 * </pre>
 *
 * <p>{@code RESOLVED} 를 쓰지 않는 이유 — 회복도 <b>사건이라 자기 행을 따로 만든다</b>
 * ({@code severity=INFO}). 앞선 이상 행을 되짚어 닫을 필요가 없다.
 * ENUM 값은 스키마에 남아 있으므로 나중에 상태 모델로 돌아갈 여지는 열려 있다.
 */
public enum AlertStatus {

    /** 미확인 */
    OPEN,

    /** 사용자가 확인함 */
    ACKNOWLEDGED,

    /** 현재 미사용 — 위 설명 참조 */
    RESOLVED
}
