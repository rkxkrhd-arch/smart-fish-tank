package com.smartfishtank.alert.domain;

/**
 * {@code alert.status} ENUM 과 값·순서가 일치한다.
 *
 * <h2>🔴 읽음은 이제 이 컬럼이 아니다 (S15P11E205-189)</h2>
 *
 * 읽음 상태는 <b>{@code alert_read(user_id, alert_id, read_at)} 테이블이 소유한다.</b>
 * 이 컬럼은 {@code OPEN} 으로만 INSERT 되고 <b>아무도 바꾸지 않는다.</b>
 *
 * <p>옮긴 이유 두 가지 —
 * ① 한 어항을 여러 사람이 본다. 컬럼이 하나뿐이라 여기 담으면 사용자 한 명만 기록되고,
 * A 가 읽으면 B 도 읽은 것이 된다.
 * ② {@code acknowledged_by}(확인처리)는 경보에 <b>대응했다</b> 는 운영 상태이고
 * 읽음은 화면에서 <b>봤다</b> 는 UI 상태다. 한 자리에 두 뜻을 담으면 반드시 꼬인다.
 *
 * <p>⚠️ <b>{@code WHERE status='OPEN'} 으로 안 읽은 개수를 세지 마라.</b>
 * {@code idx_alert_tank_status (tank_id, status)} 인덱스가 있어 그럴듯해 보이지만
 * 전부 {@code OPEN} 이라 <b>모든 알림이 안 읽음으로 나온다.</b>
 * 안 읽은 개수는 {@code tank_member} 조인 + {@code alert_read} 에 대한 {@code NOT EXISTS} 다.
 *
 * <p>컬럼을 지우지는 않는다. 아래 설명대로 상태 모델로 돌아갈 여지를 남긴다.
 *
 * <h2>원래 이 축은 "해결" 이 아니라 "읽음" 이었다</h2>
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
