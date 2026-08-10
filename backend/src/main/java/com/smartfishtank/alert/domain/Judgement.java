package com.smartfishtank.alert.domain;

import com.smartfishtank.notification.entity.Direction;
import com.smartfishtank.notification.entity.Severity;
import com.smartfishtank.sensor.entity.SensorType;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.Builder;

/**
 * 센서값 한 개에 대한 판정 결과. <b>전이 판정 이전</b>의 순수한 "지금 어떤 등급인가" 다.
 *
 * <p>{@code sensorType} 은 <b>{@code sensor.entity} 쪽</b>이다. 같은 이름의 enum 이
 * {@code notification.entity} 에도 있고 값 개수가 다르다(5값 / 6값). 변환은
 * {@code SensorTypeBridge} 한 곳에서만 한다.
 *
 * @param sensorType    입력 센서
 * @param grade         Redis {@code sev} 칸에 그대로 들어갈 등급 이름.
 *                      연속값은 {@code NORMAL/WARNING/CRITICAL}, 암모니아는
 *                      {@code SAFE/ALERT/ALARM/TOXIC} 이라 문자열로 통일했다
 * @param abnormal      알림 대상 등급인가
 * @param severity      {@code alert.severity} · 푸시 {@code data.severity} — 처리 긴급도(3단계)
 * @param stage         {@code alert.stage} · 푸시 {@code data.stage} — 화면 표시 등급(4단계).
 *                      암모니아 {@code ALARM}/{@code TOXIC} 을 구분해 살리는 축이다
 * @param direction     상한/하한 중 어느 쪽인가(내부 어휘 {@code ABOVE}/{@code BELOW}).
 *                      정상이거나 암모니아면 {@code null}. FE 로 나갈 때 {@code UP}/{@code DOWN}
 *                      으로 변환된다 — {@code AlertDirection} 참조
 * @param measuredValue 판정에 쓴 센서값. <b>암모니아는 {@code null}</b> — 서수(0~3)를
 *                      값으로 내보내면 "평균 2.0" 같은 무의미한 집계가 만들어진다
 * @param measuredAt    측정 시각(UTC). ⚠️ Pico 시계가 +9시간 미래라 시간 조건에 쓰지 마라
 * @param band          판정에 쓴 구간. 알림 문구의 "권장 24.0~26.0℃" 가 여기서 나온다.
 *                      암모니아는 {@code null}
 */
@Builder
public record Judgement(SensorType sensorType,
                        String grade,
                        boolean abnormal,
                        Severity severity,
                        Stage stage,
                        Direction direction,
                        BigDecimal measuredValue,
                        LocalDateTime measuredAt,
                        ThresholdBand band) {
}
