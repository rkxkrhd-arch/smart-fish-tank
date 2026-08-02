package com.smartfishtank.control.dto;

import com.smartfishtank.control.entity.DispatchStatus;

import java.math.BigDecimal;

/**
 * 급여 시도 1건의 결과 — 서비스 계층 반환값.
 *
 * <p>⚠️ {@code dispatchStatus} 는 <b>"보냈는가"</b> 이지 <b>"사료가 나왔는가"</b> 가 아니다.
 * 실제 성공 여부는 {@code commands/result} 가 도착해야 알 수 있다.
 *
 * @param commandId      device_command.command_id. 거부된 경우에도 기록은 남으므로 값이 있다
 * @param dispatchStatus SENT / FAILED / PENDING
 * @param rejectReason   발행 자체를 하지 않은 경우의 사유. 정상이면 {@code null}
 * @param amountG        요청된 급여량(그램)
 * @param durationSec    환산된 회전 시간(초). 거부된 경우 {@code null}
 */
public record FeedResult(
        Long commandId,
        DispatchStatus dispatchStatus,
        String rejectReason,
        BigDecimal amountG,
        BigDecimal durationSec
) {

    public static FeedResult dispatched(Long commandId, DispatchStatus status,
                                        BigDecimal amountG, BigDecimal durationSec) {
        return new FeedResult(commandId, status, null, amountG, durationSec);
    }

    public static FeedResult rejected(Long commandId, String reason) {
        return new FeedResult(commandId, DispatchStatus.FAILED, reason, null, null);
    }

    public boolean isRejected() {
        return rejectReason != null;
    }
}
