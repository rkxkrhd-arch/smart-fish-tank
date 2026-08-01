package com.smartfishtank.notification.infra;

import java.util.List;

/**
 * 다건 발송 결과. {@link FcmSender#sendAll} 의 반환값이다.
 *
 * <h2>왜 죽은 토큰 목록만으로는 부족한가</h2>
 *
 * 예전에는 {@code List<String>}(죽은 토큰)만 돌려줬다. 그러면 <b>"한 명에게라도 도달했는가"를
 * 호출자가 알 수 없다.</b> 빈 리스트가 두 가지 정반대 상황을 동시에 뜻하기 때문이다 —
 * "전원 성공"과 "전부 실패했지만 토큰 문제는 아님"이 구분되지 않는다.
 *
 * <p>이게 문제가 되는 지점이 중복 억제다. 알림은 <b>상태 전이당 1회</b>만 나가고 이상이
 * 유지되는 동안에는 다시 보내지 않는다. 그 1회가 실패했는데 억제 창이 걸려버리면
 * 그 경보는 영구히 사라진다. 억제를 <b>도달을 확인한 뒤에만</b> 확정하려면 성공 여부가
 * 필요하다. ({@link com.smartfishtank.notification.service.NotificationDeduplicator} 참고)
 *
 * @param successCount 개별 토큰 기준 성공 건수
 * @param failureCount 개별 토큰 기준 실패 건수. 청크 전체가 터진 경우 그 청크 크기만큼 더한다
 * @param deadTokens   {@code UNREGISTERED} 로 확인된 만료 토큰 — 호출자가 DB 에서 지운다
 */
public record SendResult(int successCount, int failureCount, List<String> deadTokens) {

    /** 발송 자체를 시도하지 않은 경우(미초기화 등). 실패와 구분해야 억제가 걸리지 않는다. */
    public static SendResult skipped() {
        return new SendResult(0, 0, List.of());
    }

    /**
     * 한 명에게라도 도달했는가.
     *
     * <p>전원 도달이 아니라 <b>1건 이상</b>을 기준으로 삼는다. 어항 구성원 중 한 명의 기기가
     * 꺼져 있다고 해서 나머지가 받은 알림을 "실패"로 보고 재발송하면, 이미 받은 사람에게
     * 중복으로 간다.
     */
    public boolean anyDelivered() {
        return successCount > 0;
    }
}
