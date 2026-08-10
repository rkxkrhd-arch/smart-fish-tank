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
 *
 * <p>{@code amountG} 는 <b>저장된 급여 설정값</b>이다. 수동 급여 명령에는 급여량이 실리지 않고
 * 기기가 저장해 둔 값으로 급여하기 때문에(계약서 129행), 화면이 "몇 g 을 급여하는가" 를
 * 말하려면 이 값을 써야 한다.
 *
 * <p>🔴 {@code durationSec} 은 <b>없다</b>({@code S15P11E205-257}) — 회전 시간은 기기가 계산한다.
 */
public record FeedResponse(
        Long commandId,
        String dispatchStatus,
        String rejectReason,
        BigDecimal amountG
) {

    public static FeedResponse from(FeedResult result) {
        return new FeedResponse(
                result.commandId(),
                result.dispatchStatus().name(),
                result.rejectReason(),
                result.amountG());
    }
}
