package com.smartfishtank.control.dto;

import java.util.List;

/**
 * {@code smartfishtank/e205/config/feeder/schedules} 로 나가는 JSON.
 * <b>retain=true · QoS 1</b> ({@code FEEDER_MQTT_CONTRACT.md} 1장).
 *
 * <pre>
 * {"configVersion":1785888123456,"schedules":[{"time":"18:00","targetGrams":0.5}]}
 * </pre>
 *
 * <p>증분(diff)을 보내면 기기가 꺼져 있던 동안의 변경을 놓쳐 <b>영영 어긋난다.</b>
 * 전체 목록이면 기기가 재접속할 때 브로커가 최신 상태를 그대로 복원해 준다.
 *
 * <h2>🔴 빈 배열을 발행하지 않는다 (S15P11E205-257)</h2>
 *
 * <p>이전에는 {@code auto_control_feed=false} 일 때 {@code schedules:[]} 를 발행해
 * "자동 급여 OFF" 를 표현했다. 계약서 99-100행이 그것을 <b>금지</b>한다 —
 * 빈 배열은 기기에 저장된 급여량까지 지우고, 그러면 <b>수동 급여도 불가능</b>해진다
 * (수동 급여 명령에는 급여량이 실리지 않아 기기가 이 저장값을 쓴다 — 계약서 129행).
 *
 * <p>자동 급여 ON/OFF 는 {@link FeederAutoFeedMessage}({@code control/config} 의
 * {@code feeder} 키)가 담당한다. 이 토픽은 <b>시각·급여량 저장소</b>일 뿐이고
 * 토글 상태와 무관하게 최신값을 유지한다.
 *
 * <h2>🔴 {@code configVersion} 은 재시작해도 커져야 한다</h2>
 *
 * <p>{@code scheduler.py:93-99} 가 <b>양의 정수 + 저장값보다 커야</b> 함을 요구하고
 * ({@code <=} 면 {@code STALE_CONFIG_VERSION} 으로 거부), 그 값을 기기 플래시
 * ({@code /feeder_schedules.json})에 <b>영속화</b>한다.
 *
 * <p>그래서 프로세스 내 카운터로는 안 된다 — 재시작하면 1부터 다시 시작하고,
 * 기기에 이미 큰 값이 남아 있으면 <b>이후 모든 발행이 영구히 거부된다.</b>
 * 실제로 브로커에 {@code configVersion:1784877436}(epoch 초)이 남아 있던 것이 관측됐다
 * (2026-08-04 EC2 실측). {@code FeedingSchedulePublisher} 가 epoch 밀리초로 만든다 —
 * 재시작해도 단조 증가하고, 관측된 값과 계약서 예시({@code 2000000001})보다 크다.
 *
 * @param configVersion 기기에 저장된 이전 값보다 <b>큰</b> 양의 정수
 * @param schedules     전체 목록. 최대 1건이지만 <b>배열 형태는 계약</b>이다
 */
public record FeederSchedulesMessage(
        long configVersion,
        List<FeederScheduleMessage> schedules
) {
}
