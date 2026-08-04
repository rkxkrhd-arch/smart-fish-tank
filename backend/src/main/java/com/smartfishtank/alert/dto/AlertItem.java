package com.smartfishtank.alert.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.smartfishtank.alert.domain.AlertDirection;
import com.smartfishtank.alert.domain.Stage;
import java.time.OffsetDateTime;

/**
 * 알림 목록의 한 줄. 필드는 열 개다.
 *
 * <h2>🔴 {@code null} 인 필드는 키 자체가 빠진다</h2>
 *
 * {@code value} 와 {@code direction} 두 개다. <b>푸시 payload 와 같은 방식</b>이라
 * FE 가 두 경로를 하나의 분기로 다룬다({@code AlertNotifier} 도 {@code null} 키를 생략한다).
 * FE 요청서가 {@code value} 의 생략을 명시적으로 허용했다(2026-08-02).
 *
 * @param type       <b>FE 축이다.</b> 우리 {@code alertType} 이 아니라 센서 이름 계열이다.
 *                   변환은 {@code AlertTypeResolver} 한 곳에서만 한다
 * @param stage      화면 표시 등급(4단계). {@code severity}(3단계)로는 암모니아가 접힌다
 * @param direction  {@code UP}/{@code DOWN}. 방향이 없는 알림은 <b>키가 빠진다</b>
 * @param title      저장돼 있지 않아 조회 시점에 다시 만든다 — {@code AlertTitleResolver} 참고
 * @param body       {@code alert.message} 그대로
 * @param value      🔴 <b>문자열이다.</b> 푸시 payload 와 같은 타입이다 —
 *                   앱이 한 개념을 두 이름·두 타입으로 다루지 않게 하려는 것이고,
 *                   {@code triggeredAt} 을 푸시와 같은 이름으로 맞춘 것과 같은 취지다
 *                   (2026-08-02 FE 요청서로 확정. 그 전에는 숫자로 정했다가 뒤집혔다).
 *                   <p>문자열이라 <b>자리수가 그대로 살아 있다</b> — 숫자로 보내면
 *                   {@code 26.0} 이 JavaScript 에서 {@code 26} 이 되어 푸시의 {@code "26.0"} 과
 *                   달라 보인다. 지금은 두 경로가 같은 문자열이다.
 *                   <p>암모니아는 <b>키가 없다.</b> 저장된 값이 서수(0~3)라 화면에 띄울 숫자가 아니다
 * @param unit       표시용 기호({@code "℃"}). pH·암모니아는 <b>빈 문자열</b>이고 {@code null} 이 아니다 —
 *                   단위가 없는 값이라서 그렇고, 키는 남는다
 * @param read       내 배달 행({@code alert_delivery})의 {@code read_at} 이 채워졌나.
 *                   {@code alert.status} 와 무관하다
 * @param triggeredAt 서버가 판정한 시각. <b>한국 시각 오프셋({@code +09:00})이 붙는다.</b>
 *                   DB 는 UTC 로 저장하고 응답에서 변환한다.
 *                   ⚠️ 다른 조회 API(센서 등)는 오프셋 없이 UTC 를 내보낸다 — 표기가 다르다
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record AlertItem(
        Long alertId,
        String type,
        Stage stage,
        AlertDirection direction,
        String title,
        String body,
        String value,
        String unit,
        boolean read,
        OffsetDateTime triggeredAt
) {
}
