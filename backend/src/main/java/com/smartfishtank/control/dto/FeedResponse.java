package com.smartfishtank.control.dto;

import java.math.BigDecimal;

/**
 * {@code POST /api/v1/tanks/{tankId}/feed} 응답.
 *
 * <p>⚠️ {@code dispatchStatus} 는 <b>"보냈는가"</b> 이지 <b>"사료가 나왔는가"</b> 가 아니다.
 * 화면 문구를 이 값으로 정하되 완료로 단정하지 말 것.
 * <pre>
 * SENT      "급여를 시작했습니다"          ← 완료가 아니다
 * FAILED    "급여기에 연결할 수 없습니다"   (rejectReason 이 있으면 그 문구를 우선)
 * PENDING   "급여 결과를 확인하는 중입니다"
 * </pre>
 */
public record FeedResponse(
        Long commandId,
        String dispatchStatus,
        String rejectReason,
        BigDecimal amountG,
        BigDecimal durationSec
) {

    public static FeedResponse from(FeedResult result) {
        return new FeedResponse(
                result.commandId(),
                result.dispatchStatus().name(),
                result.rejectReason(),
                result.amountG(),
                result.durationSec());
    }
}
