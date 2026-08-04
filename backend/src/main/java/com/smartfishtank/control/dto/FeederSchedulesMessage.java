package com.smartfishtank.control.dto;

import java.util.List;

/**
 * {@code smartfishtank/e205/config/feeder/schedules} 로 나가는 JSON.
 * <b>retain=true · 항상 전체 목록</b>.
 *
 * <p>증분(diff)을 보내면 기기가 꺼져 있던 동안의 변경을 놓쳐 <b>영영 어긋난다.</b>
 * 전체 목록이면 기기가 재접속할 때 브로커가 최신 상태를 그대로 복원해 준다.
 *
 * <p>🔴 retain=true 는 <b>덮어쓰기</b>다. 빈 목록을 발행하면 급여기의 예약이 통째로 지워진다.
 * 그래서 이 메시지는 <b>예약 CRUD 가 성공한 직후에만</b> 나간다 — 부팅 때 자동 발행하지 않는다.
 *
 * @param revision 발행할 때마다 올라가는 번호. 기기가 같은 번호를 또 받으면 무시해도 된다
 */
public record FeederSchedulesMessage(
        long revision,
        List<FeederScheduleMessage> schedules
) {
}
