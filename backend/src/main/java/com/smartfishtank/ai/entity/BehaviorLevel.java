package com.smartfishtank.ai.entity;

import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;

/**
 * AI 파트가 내린 행동 판정. {@code vision_result.abnormal_behavior} 에 문자열로 담긴다.
 *
 * <pre>
 * LOW      저활동 — 평소보다 움직이지 않는다.  폐사·질병 의심
 * NORMAL   이상 없음
 * HIGH     과활동 — 평소보다 과하게 움직인다.  스트레스 의심
 * </pre>
 *
 * <h2>🔴 판정은 우리가 하지 않는다</h2>
 *
 * 이 값은 <b>Jetson 이 상대 평가로 만든 결과</b>다(2026-08-05 AI 파트 합의).
 * 기준선("이 어항의 평소")이 Jetson 안에 있어서 우리는 그것을 볼 수 없다.
 *
 * <p>🚫 <b>{@code activity_level} 로 이 값을 다시 계산하거나 검증하지 마라.</b> 계산하려면
 * 창 길이·평균·임계 계수를 우리가 정해야 하고, 그 순간 <b>기준선이 두 개</b>가 된다 —
 * Jetson 은 {@code LOW} 라는데 우리 계산은 정상인 상황에서 무엇을 믿을지 정할 방법이 없다.
 * 2026-08-05 이전 브리핑에 있던 편차·표준편차 판정 설계는 이 합의로 폐기됐다.
 *
 * <p>같은 이유로 <b>방향을 값에서 추론하지도 않는다.</b> {@code activityLevel} 은 의도된 범위가
 * 0~100 이지만 <b>변환 기준이 아직 미정</b>이다("실제 어항 영상을 수집한 후 조정" —
 * {@code ai/README.md} 분석 정책). 산출식이 바뀌면 분포도 바뀌므로 절대값으로는
 * "높다/낮다" 를 정할 수 없다. AI 가 자세·궤적으로 판정했다면 활동량은 평범할 수도 있다.
 *
 * <h2>모르는 값은 "판정 없음" 이다 — {@code NORMAL} 이 아니다</h2>
 *
 * {@link #parse} 가 {@link Optional#empty()} 를 돌려주는 경우가 셋이다.
 *
 * <pre>
 * null·공백    필드가 안 왔다. 옛 행(2026-08-03 이전 161행)이 전부 이 경우다
 * 모르는 문자열  AI 가 값을 늘렸다. 원문은 DB 에 그대로 남아 나중에 확인할 수 있다
 * </pre>
 *
 * 🔴 이걸 {@code NORMAL} 로 접으면 <b>"정상으로 돌아왔습니다" 알림이 잘못 나간다.</b>
 * 판정 경로는 {@code empty} 를 만나면 알림도 상태 갱신도 하지 않는다.
 */
public enum BehaviorLevel {

    /** 저활동. 폐사·질병 의심이라 과활동보다 급하다. */
    LOW,

    /** 이상 없음. AI 가 5초마다 이 값도 보낸다 — 그래서 회복 전이를 볼 수 있다. */
    NORMAL,

    /** 과활동. 스트레스 의심. */
    HIGH;

    /**
     * 대소문자와 앞뒤 공백을 봐준다.
     *
     * <p>{@code AmmoniaLevel.parse} 는 정확히 일치할 때만 받는데 여기는 한 칸 느슨하다.
     * 그쪽 값은 <b>우리가 만들어 우리가 읽는</b> 것({@code TelemetryMapper} 가 채운다)이라
     * 표기가 흔들릴 일이 없지만, 이 값은 <b>다른 팀이 발행</b>한다.
     * {@code "low"} 하나 때문에 경보를 통째로 잃는 쪽이 더 나쁘다.
     *
     * <p>그래도 <b>DB 에는 원문을 그대로 저장</b>하므로 표기가 어긋난 사실 자체는 남는다.
     *
     * @return 모르는 값이면 {@code empty}. <b>{@code NORMAL} 로 떨어뜨리지 않는다</b>
     */
    public static Optional<BehaviorLevel> parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        return Arrays.stream(values())
                .filter(v -> v.name().equals(normalized))
                .findFirst();
    }

    /** 알림을 낼 상태인가. {@code NORMAL} 만 아니다. */
    public boolean abnormal() {
        return this != NORMAL;
    }
}
