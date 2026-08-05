package com.smartfishtank.sensor.dto;

import com.smartfishtank.alert.domain.Stage;
import com.smartfishtank.sensor.domain.TankLevelState;
import com.smartfishtank.sensor.entity.SensorType;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * {@code GET /api/v1/tanks/{tankId}/sensors/latest} 응답.
 *
 * <p>센서별로 <b>각각</b> 최신 1건을 담는다. "최신 {@code measured_at} 의 행 전부" 가 아니다 —
 * 지금 {@code PH}·{@code AMMONIA} 센서가 고장나 <b>행 자체가 없어서</b> 그렇게 하면 두 센서가 통째로 빠진다.
 * 센서별로 뽑아야 "pH 는 3시간 전 값" 같은 표현이 가능하다.
 */
public record SensorLatestResponse(
        Long tankId,
        LocalDateTime serverTime,
        List<Item> sensors
) {

    /**
     * @param ageSeconds 이 값을 <b>우리가 받은 지</b> 몇 초 지났나. {@code received_at} 기준이다.
     *                   {@code measured_at} 을 쓰지 않는 이유는 Pico 시계가 +9시간 미래라
     *                   음수가 나오기 때문이다. {@code received_at} 은 우리 시계라 기기 버그에 면역이다.
     * @param stale      {@code ageSeconds} 가 임계값을 넘었나. <b>기기가 죽었을 때 옛 값을
     *                   현재값처럼 보여주는 것을 막는 유일한 방어선이다.</b>
     *                   telemetry 가 {@code retain=true} 라 Pico 가 꺼져 있어도 앱 재시작 때
     *                   낡은 값이 "현재값" 으로 재배달된다 — 2026-07-30 실측으로 확인했다.
     * @param clockSkewSeconds {@code measuredAt - receivedAt}. 기기 시계가 얼마나 어긋났는지 그대로 노출한다.
     *                   Pico 는 현재 약 +32,400초(9시간)다. 0 에 가까워지면 HW 가 고친 것이다.
     * @param stage      정상/주의/위험 배지(S15P11E205-258). {@code Stage} 는 4값이지만
     *                   수질 센서에서는 {@code NORMAL}·{@code CAUTION}·{@code DANGER} 셋만 나온다.
     *                   <p><b>등급의 출처가 센서마다 다르다.</b>
     *                   <pre>
     *                   수온·pH        도감 교집합 ± 여유폭 (SpeciesThresholdResolver)
     *                   수위·염도      접점 조합이 만든 물리 등급 (TankLevelState)
     *                   </pre>
     *                   🔴 <b>수위와 염도는 반드시 같은 값이다.</b> 염도가 수위에서 역산한
     *                   파생값이라 원인이 하나뿐인데, 등급을 따로 계산하면 한 사건에 화면이
     *                   두 등급을 말한다(수위 주의 구간의 염도가 도감으로는 위험으로 나온다).
     *                   <p>{@code null} 인 경우 — 어종이 0행이면 수온·pH 가, 암모니아는 항상
     *                   ({@code status} 칸에 등급 이름이 그대로 있다), 보충통은 항상.
     *                   <p>🔴 {@code null} 을 {@code NORMAL} 로 읽지 마라. "모른다" 와 "정상" 은 다르다.
     * @param levelState 염도 전용 — 이 추정치를 만든 수위 등급
     *                   ({@code NORMAL}·{@code CAUTION}·{@code DANGER}).
     *                   <p>염도는 측정값이 아니라 접점 두 개에서 증발 보존으로 역산한 값이라
     *                   <b>관측 가능한 값이 셋뿐</b>이다({@code SalinityCalculator}). 그런데
     *                   {@code value} 는 {@code 35.3853} 처럼 넷째 자리까지 나와 측정값처럼 보인다 —
     *                   이 칸이 그 거짓 정밀도의 해답이다. 숫자 대신 등급을 보여주면 정직해진다.
     *                   <p>수위 칸에는 넣지 않는다 — 그쪽은 {@code stage} 가 이미 같은 것을 말하고,
     *                   같은 사실을 두 칸에 실으면 한쪽만 바뀌는 사고가 난다.
     * @param sg         염도 전용 — 같은 값을 <b>비중(SG)</b> 으로 환산한 것
     *                   ({@code S15P11E205-271}). 다른 센서는 {@code null} 이다.
     *                   <p>🔴 <b>{@code value}(ppt)와 같은 값이고 단위만 다르다.</b>
     *                   화면은 이쪽을 쓴다 — 사용자가 비중계로 읽고 입력하는 값이 SG 라
     *                   ppt 로 보여주면 자기가 넣은 1.023 과 화면의 30.56 이 따로 논다.
     *                   <p>{@code value} 를 ppt 로 남겨 두는 이유는 판정 구간
     *                   ({@code marine_species} 26.60~33.20)과 그래프가 ppt 라서다.
     *                   {@code SalinityBaselineResponse} 가 같은 이유로 둘 다 내린다.
     *                   <p>⚠️ ppt 를 되돌린 값이라 사용자가 입력한 SG 와 <b>마지막 자리가
     *                   다를 수 있다</b>({@code DECIMAL(10,4)} 반올림 + 왕복 환산).
     */
    public record Item(
            SensorType sensorType,
            BigDecimal value,
            String unit,
            String status,
            LocalDateTime measuredAt,
            LocalDateTime receivedAt,
            long ageSeconds,
            boolean stale,
            long clockSkewSeconds,

            // ── 판정 (S15P11E205-258) ──
            Stage stage,

            // ── 염도 전용 ──
            TankLevelState levelState,
            BigDecimal sg
    ) {
    }
}
