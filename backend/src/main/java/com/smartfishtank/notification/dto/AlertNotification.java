package com.smartfishtank.notification.dto;

import com.smartfishtank.notification.entity.NotificationType;
import com.smartfishtank.notification.entity.SensorType;
import com.smartfishtank.notification.entity.Severity;
import java.time.Instant;
import java.util.Map;
import lombok.Builder;

/**
 * 발송 요청 한 건. {@link com.smartfishtank.notification.service.AlertNotifier} 의 입력이다.
 *
 * <p><b>{@code Alert} 엔티티에 의존하지 않는다.</b> 이상치 판정(Epic {@code -19})이 아직
 * 없어 alert 도메인이 어떤 모습일지 확정되지 않았다. 원시 값만 받게 해두면 그쪽이 완성될 때
 * 호출 한 줄만 추가하면 되고, 지금 서로의 진행을 막지 않는다. 경계는 {@code alert} 레코드다.
 *
 * <p>파라미터를 나열하지 않고 record + {@code @Builder} 로 받는 이유 — 값이 9개인데
 * {@code Long} 두 개와 {@code String} 두 개가 인접해 있다. 위치 인자로 넘기면
 * {@code title} 과 {@code body} 를 맞바꿔도 컴파일이 통과하고, 알림 문장이 뒤집힌 채
 * 사용자에게 나간다. 필드명을 강제하면 그 실수가 불가능해진다.
 *
 * <pre>
 * AlertNotification.builder()
 *         .tankId(7L).alertId(42L)
 *         .type(NotificationType.SENSOR_ABNORMAL)
 *         .severity(Severity.WARNING)
 *         .sensorType(SensorType.TEMPERATURE)
 *         .triggeredAt(Instant.now())
 *         .title(msg.title()).body(msg.body())
 *         .extra(Map.of("value", "29.3", "direction", "UP"))
 *         .build();
 * </pre>
 *
 * @param tankId      대상 어항. 필수
 * @param alertId     경보 식별자. FE 가 탭했을 때 상세로 이동하는 데 쓴다. 경보에 연결되지
 *                    않은 알림(급여 완료 등)은 {@code null}
 * @param type        무슨 일이 일어났는가. 필수. <b>이 값이 그대로 payload 에 나가지 않는다</b> —
 *                    {@code data.type} 은 {@code PushType}(센서명 축)이다
 * @param severity    얼마나 심각한가. 필수
 * @param sensorType  어느 센서인가. 센서와 무관한 알림은 {@code null}
 * @param triggeredAt <b>판정을 내린 서버 시각.</b> {@code alert} 행을 만들 때 쓴 그 값이고,
 *                    행이 없는 알림(지속 알림 등)은 발송 시점의 서버 시각이다.
 *                    <p>🔴 센서의 <b>측정</b> 시각이 아니다. Pico 가 한국 시각을 재놓고 UTC
 *                    라벨을 붙여 보내서 +9시간 미래로 온다(2026-08-01 HW 담당자 확인,
 *                    실측 clockSkewSeconds 32399 와 일치). 그래서 측정 시각은 화면에 쓸 수 없다.
 *                    기기가 신고한 값 자체는 {@code alert.measured_at} 컬럼에 그대로 저장되므로
 *                    HW 가 시계를 고치면 그때 살아난다.
 *                    <p>키 이름이 {@code triggeredAt} 인 이유는 {@code -189} 목록 API 응답도
 *                    같은 이름·같은 의미로 내려주기 때문이다. FE 가 한 개념을 두 이름으로
 *                    다루지 않게 한다. {@code null} 이면 {@code AlertNotifier} 가 현재 시각으로 채운다
 * @param title       사용자가 읽는 제목
 * @param body       사용자가 읽는 본문
 * @param extra      센서별 선택 필드({@code value} · {@code unit} · {@code thresholdMin} ·
 *                   {@code grade} 등). {@code null} 가능.
 *                   <b>고정 스키마로 강제하지 않는 이유</b> — 암모니아는 범위가 아니라
 *                   등급이라 {@code thresholdMin/Max} 대신 {@code grade} · {@code ppmRef} 를
 *                   쓴다. 센서 종류에 따라 필드 구성이 다르므로 공통 필드는
 *                   {@code AlertNotifier} 가 보장하고 나머지는 여기로 받는다.
 */
@Builder
public record AlertNotification(
        Long tankId,
        Long alertId,
        NotificationType type,
        Severity severity,
        SensorType sensorType,
        Instant triggeredAt,
        String title,
        String body,
        Map<String, String> extra
) {
}
