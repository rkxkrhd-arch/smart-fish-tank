package com.smartfishtank.actuator.dto;

import java.util.List;

/**
 * {@code GET /api/v1/tanks/{tankId}/actuators} 응답.
 *
 * <p><b>배열은 항상 같은 길이·같은 순서다.</b> DB 에 행이 없어도 {@code UNKNOWN} 으로 채워 내린다.
 * 홈 화면이 고정 그리드를 그리는데 길이가 들쭉날쭉하면 칸이 흔들리고, FE 가 "없으면 숨김" 을
 * 구현하면 <b>장치가 사라진 것인지 아직 모르는 것인지</b> 구분할 수 없게 된다.
 *
 * <p>배열을 그대로 내리지 않고 객체로 감싸는 이유는 나중에 필드가 늘어도 계약이 깨지지 않게
 * 하기 위해서다({@code UnreadCountResponse} 와 같은 판단).
 */
public record ActuatorStatusResponse(List<ActuatorStatusItem> actuators) {
}
