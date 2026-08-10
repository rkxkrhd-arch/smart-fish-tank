package com.smartfishtank.device.domain;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.Set;

/**
 * 어항 하나의 직전 오프라인 상태. Redis 에 JSON 으로 저장된다.
 *
 * <pre>
 * KEY    tank:{tankId}:liveness     String · TTL 7일
 * VALUE  {"offline":["PICO"],"since":"2026-08-02T09:12:00Z","alertId":812}
 * </pre>
 *
 * <h2>이 상태가 없으면 무슨 일이 벌어지나</h2>
 *
 * 스케줄러는 60초마다 돈다. 상태를 기억하지 않으면 <b>매 틱이 "방금 끊겼다" 로 보여
 * 1분마다 {@code alert} 행이 하나씩 쌓인다</b>(하루 1,440행). 억제 창은 푸시만 막고
 * 행 생성은 막지 못한다. 그래서 상태 기계가 본체이고 억제 창은 2차 방어선이다.
 *
 * <p>{@code AlertPipeline} 이 지속 알림에서 행을 만들지 않는 것과 같은 문제의식이다 —
 * 같은 사건이 목록에 여러 줄로 보이면 <b>사용자가 상황이 악화된 것으로 오해한다.</b>
 *
 * <h2>{@code since} 가 {@link String} 인 이유</h2>
 *
 * {@code JudgeState.at} 과 같은 형식을 쓴다. Redis 에 들어가는 값은 순수 JSON 이어야 하고,
 * {@code Instant} 를 그대로 두면 {@code ObjectMapper} 설정(JavaTimeModule 등록 여부,
 * {@code WRITE_DATES_AS_TIMESTAMPS})에 따라 표현이 바뀌어 <b>설정을 바꾼 날 옛 값이 통째로
 * 안 읽힌다.</b> ISO-8601 문자열로 고정하면 그 결합이 사라진다.
 *
 * <h2>{@code offline} 이 비어 있는 값은 저장하지 않는다</h2>
 *
 * 복구되면 키를 <b>지운다</b>. 빈 집합을 남겨 두면 "상태 없음" 과 "온라인" 두 표현이 같은 뜻을
 * 갖게 되고, 어느 쪽이 정본인지 코드가 매번 물어야 한다. <b>상태가 없다 = 온라인</b> 하나로 통일한다.
 *
 * @param offline 오프라인으로 판정된 기기들. 비어 있지 않다
 * @param since   이 오프라인 사건이 시작된 서버 시각(ISO-8601 UTC). 진단용이고 판정에 쓰지 않는다
 * @param alertId 이 사건으로 만든 {@code alert} 행. 복구 알림이 같은 사건임을 가리키는 데 쓴다.
 *                행 생성이 실패했으면 {@code null}
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record OfflineState(Set<MonitoredDevice> offline, String since, Long alertId) {
}
