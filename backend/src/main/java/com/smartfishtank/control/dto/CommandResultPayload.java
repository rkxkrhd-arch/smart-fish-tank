package com.smartfishtank.control.dto;

import java.math.BigDecimal;

/**
 * {@code smartfishtank/e205/commands/result} 로 들어오는 JSON.
 *
 * <p>🔴 <b>필드 이름과 값 집합이 아직 HW 미확정이다.</b> 급여기 라즈베리파이 코드가 이 저장소에
 * 없어 읽어볼 수도 없다. 그래서 이 record 는 "모르는 것에 대해 방어적으로" 설계됐다.
 *
 * <p><b>{@code status} 를 enum 이 아니라 {@code String} 으로 받는 이유</b> —
 * {@code EventResult} 로 직접 받으면 우리가 모르는 값({@code "TIMEOUT"} 등)이 왔을 때
 * Jackson 이 <b>파싱 단계에서</b> 예외를 던진다. 그러면 payload 전체를 잃어 로그에도 아무것도
 * 남지 않는다. 문자열로 받아 우리 코드가 판단하면 모르는 값이 와도 원문을 남길 수 있다.
 *
 * <p>{@code finishedAt} 도 같은 이유로 {@code String} 이다. 기기 시계가 어긋나 있다는 관측이 있고
 * ({@code MqttTopics.java:62-67}) 형식이 확정되지 않았다. 시각 파싱 실패가 메시지 전체를 죽이면 안 된다.
 *
 * <p>모르는 필드가 더 와도 파싱은 통과한다 — 주입받는 {@code ObjectMapper} 가
 * {@code FAIL_ON_UNKNOWN_PROPERTIES=false} 이기 때문이다. 직접 {@code new ObjectMapper()} 를
 * 만들면 이 성질이 사라진다({@code VisionService.java:86-88}).
 *
 * @param commandId  수동 급여의 결과면 채워진다. 예약 실행이면 {@code null}
 * @param scheduleId 예약 실행일 때만
 */
public record CommandResultPayload(
        Long commandId,
        Long scheduleId,
        String status,
        String reason,
        BigDecimal durationSec,
        String finishedAt
) {
    /** 이 값만 성공으로 본다. 나머지는 전부 실패다 — 모르는 값을 성공으로 오인하면 안 된다. */
    public static final String STATUS_SUCCESS = "SUCCESS";
}
