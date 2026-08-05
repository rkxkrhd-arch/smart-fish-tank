package com.smartfishtank.control.dto;

import java.math.BigDecimal;

/**
 * 예약 목록의 항목 하나. <b>모양은 {@code FEEDER_MQTT_CONTRACT.md} 1장이 고정했다.</b>
 *
 * <pre>
 * {"time":"18:00","targetGrams":0.5}
 * </pre>
 *
 * <h2>🔴 그램을 그대로 보낸다 — 초로 환산하지 않는다 (S15P11E205-257)</h2>
 *
 * <p>이전에는 {@code durationSec}(모터 회전 시간)을 보냈고 백엔드가
 * {@code actuator.feed_g_per_sec} 으로 환산했다. 계약서 56행이 그 책임을 <b>Pico 로 옮겼다</b> —
 * 실제 서보 작동 시간은 기기가 자기 {@code gramsPerSecond} 보정값으로 계산한다.
 *
 * <p>덕분에 {@code actuator.feed_g_per_sec} 이 <b>필요 없어졌다.</b> 그 컬럼은 실측값이 없어
 * 계속 {@code NULL} 이었고, 그래서 모든 급여 명령이 환산 단계에서 막혀 있었다.
 * <b>컬럼은 남겨 둔다</b> — 아무도 읽지 않는 nullable 컬럼이라 해가 없고, 드롭은 별도
 * 마이그레이션이다(이미 적용된 {@code V20260802_195} 를 편집하면 Flyway 체크섬이 깨진다).
 *
 * <h2>⚠️ 이 record 에 필드를 더하지 마라</h2>
 *
 * <p>계약서 46-54행이 <b>보내지 않을 필드</b>를 명시했다 —
 * {@code scheduleId} · {@code daysOfWeek} · {@code durationSec} · {@code type} · {@code issuedAt}.
 *
 * <p>🔴 <b>다만 이 저장소에 커밋된 펌웨어는 {@code scheduleId} 를 요구한다</b>
 * ({@code smartFishTank_HW/scheduler.py:42-44} — 없으면 {@code _normalize} 가 {@code None} 을 주고
 * {@code update()} 가 {@code ValueError("invalid feeder schedule")} 로 목록 전체를 거부한다).
 * 계약서를 정본으로 삼기로 했으므로({@code S15P11E205-257} 결정) 여기서는 넣지 않는다.
 * <b>HW 팀의 펌웨어 갱신이 전제다</b> — 갱신 전에는 예약 설정이
 * {@code INVALID_SCHEDULE_CONFIG} 로 거부된다.
 *
 * @param time        <b>한국 시간 벽시계</b> {@code "HH:mm"}. epoch·UTC 가 아니다 —
 *                    "매일 18:00" 은 반복 규칙이지 순간이 아니다
 * @param targetGrams 한 번에 급여할 사료량(그램)
 */
public record FeederScheduleMessage(
        String time,
        BigDecimal targetGrams
) {
}
