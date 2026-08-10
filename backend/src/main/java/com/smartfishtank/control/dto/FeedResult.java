package com.smartfishtank.control.dto;

import com.smartfishtank.control.entity.DispatchStatus;

import java.math.BigDecimal;

/**
 * 급여 시도 1건의 결과 — 서비스 계층 반환값.
 *
 * <p>⚠️ {@code dispatchStatus} 는 <b>"보냈는가"</b> 이지 <b>"사료가 나왔는가"</b> 가 아니다.
 * 실제 성공 여부는 {@code commands/result} 가 도착해야 알 수 있다.
 *
 * <p>🔴 <b>{@code durationSec} 을 없앴다</b>({@code S15P11E205-257}) — 회전 시간은 기기가
 * 자기 {@code gramsPerSecond} 보정값으로 계산하므로(계약서 56행) 백엔드는 알지 못한다.
 * 모르는 값을 응답에 담으면 화면이 그것을 근거로 문구를 만든다.
 *
 * @param commandId      device_command.command_id. 거부된 경우에도 기록은 남으므로 값이 있다
 * @param dispatchStatus SENT / FAILED / PENDING
 * @param rejectReason   발행 자체를 하지 않은 경우의 사유. 정상이면 {@code null}
 * @param amountG        기기가 급여할 양(그램). <b>저장된 설정값</b>이다 — 요청 본문이 아니다
 */
public record FeedResult(
        Long commandId,
        DispatchStatus dispatchStatus,
        String rejectReason,
        BigDecimal amountG
) {

    public static FeedResult dispatched(Long commandId, DispatchStatus status, BigDecimal amountG) {
        return new FeedResult(commandId, status, null, amountG);
    }

    public static FeedResult rejected(Long commandId, String reason) {
        return new FeedResult(commandId, DispatchStatus.FAILED, reason, null);
    }

    public boolean isRejected() {
        return rejectReason != null;
    }
}
