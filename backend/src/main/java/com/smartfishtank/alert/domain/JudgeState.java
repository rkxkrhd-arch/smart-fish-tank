package com.smartfishtank.alert.domain;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.math.BigDecimal;

/**
 * Redis 에 보관하는 센서 하나의 직전 판정 상태.
 *
 * <pre>
 * KEY    tank:{tankId}:judge     Hash · TTL 1시간, 갱신할 때마다 연장
 * FIELD  sensor_type
 * VALUE  {"v":25.4,"sev":"WARNING","at":"2026-08-01T05:00:00Z","alertId":42}
 *        {"sev":"SAFE","at":"…","alertId":43}       ← 암모니아. 값 칸이 없다
 * </pre>
 *
 * <h2>급변용 기준점은 넣지 않는다</h2>
 *
 * 급변 판정용 기준점({@code base}·{@code baseAt})을 따로 두는 안은 채택하지 않았다.
 * {@code v} 는 매 메시지마다 덮어써지므로 <b>인접 두 점 비교</b>가 되어 노이즈에 그대로 걸린다.
 * 필요해지면 그때 {@code base} 를 붙인다. 지금 만들지 않는다.
 *
 * <h2>읽는 곳은 판정 엔진뿐이다</h2>
 *
 * 조회 API 는 MySQL({@code sensor_reading})을 보고 FE 는 MQTT 를 직접 구독한다.
 * <b>화면용 현재값 캐시가 아니다.</b> 여기서 값을 꺼내 쓰는 코드를 만들지 마라.
 *
 * <h2>{@code alertId} 를 함께 들고 다니는 이유</h2>
 *
 * 지속 알림(등급이 그대로일 때 창 주기마다 다시 알리는 것)은 <b>새 {@code alert} 행을
 * 만들지 않는다.</b> 5초 주기라 행이 폭증하고, 같은 사건이 목록에 여러 줄로 보여
 * 사용자가 상황이 악화된 것으로 오해한다.
 *
 * <p>그렇다고 {@code alertId} 없이 보내면 사용자가 그 푸시를 눌러도 상세로 갈 수 없다.
 * 전이 때 만든 행의 id 를 여기 저장해 두고 지속 알림이 <b>그대로 재사용</b>한다.
 * 결과적으로 행은 전이마다 하나, 목록은 한 줄, 어느 푸시를 눌러도 같은 상세 화면이다.
 *
 * <p>상태가 없거나 Redis 를 못 읽으면 {@code alertId} 도 없다. 그때는 키를 넣지 않고 보낸다 —
 * "없는 키는 넣지 않는다" 는 payload 규칙 그대로다.
 *
 * <h2>{@code at} 이 측정 시각이 아니라 판정 시각인 이유</h2>
 *
 * Pico 시계가 +9시간 미래라(clockSkewSeconds 32399 실측) 측정 시각을 넣으면
 * <b>상태의 나이를 잴 수 없다</b> — 나이가 음수로 나와 "항상 신선함" 이 된다.
 * 같은 함정을 {@code SensorQueryService} 의 {@code ageSeconds} 주석이 이미 기록해 뒀다.
 *
 * @param v       직전 센서값. 암모니아는 {@code null} 이라 JSON 에서 키째 빠진다
 * @param sev     직전 등급 이름
 * @param at      그 판정을 내린 서버 시각(UTC ISO-8601)
 * @param alertId 그 전이가 만든 {@code alert} 행의 id. <b>지속 알림이 이걸 재사용한다</b> —
 *                아래 설명 참조. 저장에 실패했거나 알 수 없으면 {@code null}
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record JudgeState(BigDecimal v, String sev, String at, Long alertId) {
}
