package com.smartfishtank.control.dto;

import java.util.List;

/**
 * {@code smartfishtank/e205/config/feeder/schedules} 로 나가는 JSON.
 * <b>retain=true · 항상 전체 목록</b>.
 *
 * <pre>
 * {"configVersion":7,"schedules":[{"scheduleId":1,"time":"18:00","durationSec":2.5}]}
 * </pre>
 *
 * <p>증분(diff)을 보내면 기기가 꺼져 있던 동안의 변경을 놓쳐 <b>영영 어긋난다.</b>
 * 전체 목록이면 기기가 재접속할 때 브로커가 최신 상태를 그대로 복원해 준다.
 *
 * <p>🔴 retain=true 는 <b>덮어쓰기</b>다. 빈 목록을 발행하면 급여기의 예약이 통째로 지워진다.
 * 그래서 이 메시지는 <b>급여 설정 저장이 성공한 직후에만</b> 나간다 — 부팅 때 자동 발행하지 않는다.
 *
 * <h2>🔴 {@code revision} → {@code configVersion} 으로 고쳤다 (S15P11E205-249)</h2>
 *
 * <p>브로커 retained 메시지를 뜯어 확인했다(2026-08-04, EC2 실측).
 *
 * <pre>
 * 브로커에 남아 있던 것   {"configVersion":1784877436,"schedules":[]}
 * 기기가 되돌려주는 것    status/feeder → "scheduleConfigVersion": 1784877436
 * </pre>
 *
 * <p>두 값이 정확히 같다 — <b>펌웨어는 {@code configVersion} 을 읽는다.</b>
 * 우리는 {@code revision} 으로 보내고 있었고, 그러면 기기가 버전을 못 읽어
 * 같은 목록이 다시 온 것인지 새 목록인지 구분하지 못한다.
 *
 * <h2>1건이어도 배열이다</h2>
 *
 * <p>{@code S15P11E205-249} 에서 어항당 예약을 1개로 접었지만 배열 형태는 유지한다 —
 * 펌웨어 계약이기 때문이다. {@code auto_control_feed=false} 면 <b>빈 배열</b>이 나가고,
 * 그게 "자동 급여 OFF"(기기가 예약을 잊는다)의 표현이다.
 *
 * <p>🔴 <b>OFF 에서 발행을 생략하면 안 된다.</b> 이 토픽은 {@code retain=true} 라
 * 발행을 건너뛰면 브로커에 남아 있던 옛 목록이 그대로 살아 있고, 급여기가 재접속할 때
 * 그것을 받아 <b>껐는데도 계속 급여한다.</b> 빈 배열을 덮어써야 실제로 꺼진다.
 *
 * @param configVersion 발행할 때마다 올라가는 번호. 기기가 같은 번호를 또 받으면 무시해도 된다.
 *                      <b>순서 판단용이 아니라 중복 힌트</b>이고 정본은 {@code schedules} 배열이다
 */
public record FeederSchedulesMessage(
        long configVersion,
        List<FeederScheduleMessage> schedules
) {
}
