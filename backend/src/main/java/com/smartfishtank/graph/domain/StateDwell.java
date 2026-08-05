package com.smartfishtank.graph.domain;

import java.math.BigDecimal;

/**
 * 어떤 <b>상태에 머문 시간</b> 한 칸. {@code S15P11E205-274}.
 *
 * <p>{@link OutsideDwell} 이 "기준선 밖" 이라는 <b>두 방향</b>을 담는 것과 달리, 이쪽은
 * 상태가 <b>유한개의 이름</b>인 지표를 담는다.
 *
 * <pre>
 * 암모니아   정상 · 주의 · 경고 · 위험        {@code sensor_reading.value} 의 서수(0~3)
 * 활동량     저활동 · 이상 없음 · 과활동      {@code vision_result.abnormal_behavior} 문자열
 * </pre>
 *
 * <h2>🔴 왜 최고 등급만으로는 부족한가</h2>
 *
 * 지금 프롬프트가 암모니아에 주는 것은 <b>최고 등급 + 이탈 횟수</b> 둘이다. 그런데
 * {@code "24시간 최고 등급: 경고"} 는 <b>1분이었는지 20시간이었는지를 구별하지 못한다.</b>
 * 모델은 그 자리에서 심각도를 판단해야 하므로 둘 중 하나로 <b>추측한다</b> —
 * 그리고 등급 이름이 무서울수록 최악으로 읽는다.
 *
 * <p>체류 시간을 주면 {@code "경고는 12분이었고 나머지 시간은 정상이었습니다"} 라고
 * 쓸 수 있다. 같은 입력에서 정반대의 안심/경고가 갈리는 자리다.
 *
 * <h2>{@code key} 를 문자열로 두는 이유</h2>
 *
 * 두 소스의 상태 표현이 다르다 — 암모니아는 {@code DECIMAL} 서수이고 활동량은
 * {@code VARCHAR(16)} 이다. 조회 계층에서 각자의 원형을 유지하려면 여기서 갈라야 하는데,
 * 그러면 같은 모양의 record 가 두 개가 된다. 대신 <b>해석은 조립부 한 곳</b>에서 한다 —
 * 암모니아는 {@link #levelOrdinal()} 로 서수를 되돌리고, 활동량은 {@code key} 를
 * {@code BehaviorLevel.parse} 에 넘긴다.
 *
 * @param key     상태의 원형. 암모니아는 {@code "2.0000"} 같은 서수 문자열,
 *                활동량은 {@code "HIGH"} 다. <b>{@code null} 일 수 있다</b> —
 *                {@code abnormal_behavior} 가 안 온 행이 실제로 있다(2026-08-03 이전 161행)
 * @param seconds 그 상태에 머문 시간(초). 계산 방식은 {@link OutsideDwell} 과 같다
 */
public record StateDwell(String key, long seconds) {

    /**
     * {@code key} 를 암모니아 서수로 되돌린다.
     *
     * <p>{@code DECIMAL(10,4)} 컬럼이라 드라이버가 {@code "2.0000"} 을 준다. 문자열을
     * {@code equals} 로 비교하면 자릿수 표기 하나로 조용히 어긋나므로 숫자로 되돌린다.
     *
     * @return 숫자로 읽을 수 없으면 {@code null} — 예외를 던지지 않는다.
     *         등급 하나를 못 읽었다고 요약 카드 전체가 폴백으로 떨어지면 안 된다
     */
    public Integer levelOrdinal() {
        if (key == null || key.isBlank()) {
            return null;
        }
        try {
            return new BigDecimal(key.trim()).setScale(0, java.math.RoundingMode.HALF_UP).intValue();
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
