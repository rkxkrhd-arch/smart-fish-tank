package com.smartfishtank.notification.dto;

import com.smartfishtank.notification.entity.UserNotificationSetting;

/**
 * 알림 설정 조회·저장 응답. <b>필드 이름이 곧 FE 계약이다</b>(2026-08-01 확정).
 *
 * <pre>
 * lowWaterRefill  temperature  salinity  ph  ammonia  feeding  behavior
 * </pre>
 *
 * <h2>{@code feed}·{@code ai} 가 아니라 {@code feeding}·{@code behavior} 인 이유</h2>
 *
 * {@code mobile/constants/notification-settings-mock.ts} 에는 {@code feed}·{@code ai} 로 적혀 있다.
 * 그 파일은 <b>계약이 아니다</b> — 그 {@code id} 는 화면의 로컬 {@code useState} 키와 React key
 * 로만 쓰이고 네트워크를 타지 않는다(확인 시점에 {@code mobile/lib/api/} 에 알림 설정
 * 클라이언트 자체가 없었다). API 가 없던 시절에 화면을 그리려고 붙인 임시 라벨이다.
 *
 * <pre>
 * ai 는 알림의 대상(이상 행동)이 아니라 구현 수단(AI 비전)을 가리킨다
 *    → 판정이 규칙 기반으로 바뀌면 키 이름이 거짓말이 된다
 * 나머지 5개는 이미 서버 축(PushType)과 같다
 *    → 5/7 만 맞추면 변환표가 남고, 변환표는 오타가 조용히 통과하는 자리다
 * </pre>
 *
 * <p>예외는 {@code lowWaterRefill} 하나다. 센서명이 아니라 액추에이터명(자동 보충)인데
 * FE 화면 라벨("저수위 자동 보충 알림")과 맞춘 것이라 그대로 둔다.
 * 서버에서는 {@code PushType.WATER_LEVEL} 에 대응하고 센서 두 개가 거기 접혀 있다.
 *
 * <p>🔴 <b>이 이름을 바꾸면 FE 의 토글 저장이 조용히 실패한다.</b> 서버는 못 알아들은 키를
 * 무시하고 200 을 주기 때문에 화면에는 아무 오류도 안 뜬다.
 */
public record NotificationSettingResponse(
        boolean lowWaterRefill,
        boolean temperature,
        boolean salinity,
        boolean ph,
        boolean ammonia,
        boolean feeding,
        boolean behavior
) {

    public static NotificationSettingResponse from(UserNotificationSetting setting) {
        return new NotificationSettingResponse(
                setting.isLowWaterRefill(),
                setting.isTemperature(),
                setting.isSalinity(),
                setting.isPh(),
                setting.isAmmonia(),
                setting.isFeeding(),
                setting.isBehavior());
    }

    /**
     * 설정 행이 없는 사용자에게 내려줄 값 — <b>전부 켜짐</b>.
     *
     * <p>발송 필터의 fail-open 과 같은 답을 준다. 두 곳이 다르면 화면에는 꺼져 보이는데
     * 알림은 오는(또는 그 반대의) 상태가 되어 사용자가 설정을 믿지 못하게 된다.
     */
    public static NotificationSettingResponse allEnabled() {
        return new NotificationSettingResponse(true, true, true, true, true, true, true);
    }
}
