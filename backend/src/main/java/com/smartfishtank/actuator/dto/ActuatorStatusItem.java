package com.smartfishtank.actuator.dto;

import com.smartfishtank.control.entity.ActuatorState;
import com.smartfishtank.control.entity.ActuatorType;

import java.time.LocalDateTime;

/**
 * 장치 한 대의 상태.
 *
 * @param type      장치 종류. FE 는 이 값으로 아이콘·라벨을 고른다(서버가 라벨을 내리지 않는다 —
 *                  문구는 화면의 몫이고, 서버가 정하면 다국어·문구 수정에 배포가 필요해진다)
 * @param state     {@code ON}/{@code OFF}/{@code UNKNOWN}
 * @param updatedAt 이 상태를 <b>서버가 받은</b> 시각(UTC). 기기 시계가 아니다
 */
public record ActuatorStatusItem(
        ActuatorType type,
        ActuatorState state,
        LocalDateTime updatedAt
) {
}
