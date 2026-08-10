package com.smartfishtank.actuator.dto;

import java.util.List;

/**
 * 장치 제어 화면 한 판. <b>배열은 항상 고정 길이·고정 순서</b>다.
 *
 * <p>고정 길이인 이유 — 화면이 칸 수를 응답에 따라 바꾸면 장치가 하나 빠졌을 때
 * <b>레이아웃이 조용히 달라지고 사용자는 그 사실을 모른다.</b>
 * 데이터가 없는 장치는 {@code power=UNKNOWN}·{@code updatedAt=null} 로 채워 보낸다.
 *
 * <p>순서는 {@code DeviceControlService.DISPLAY_ORDER} 가 정한다.
 */
public record DeviceControlResponse(List<DeviceControlItem> devices) {
}
