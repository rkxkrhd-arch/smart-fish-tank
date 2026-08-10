package com.smartfishtank.graph.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * 부분 집계 하나. <b>서로 다른 소스에서 나온 조각을 손실 없이 합치기 위한 자료형</b>이다.
 *
 * <p><b>🔴 평균이 아니라 합({@link #sum})을 들고 다니는 것이 핵심이다.</b>
 * 평균끼리는 그냥 못 더한다 — 표본 수가 다르면 가중치를 줘야 하고, 그 가중치를 매번
 * 호출부가 챙기면 한 군데만 빠뜨려도 조용히 틀린 숫자가 나온다.
 * 합과 개수로 들고 다니면 {@link #merge(Aggregate)} 가 <b>결합법칙을 만족</b>해서
 * 몇 조각을 어떤 순서로 합치든 결과가 같다.
 *
 * <p>이게 필요한 이유가 두 군데다.
 * <ul>
 *   <li><b>일 그래프</b> — 1시간 롤업 24개를 하루로 묶는다. 버킷마다 표본 수가 다르다
 *       (Pico 가 5~10분씩 끊긴다). 실측에서 가중평균 24.40 vs 단순평균 26.50 으로
 *       <b>2.1 이나 벌어졌다.</b></li>
 *   <li><b>24시간 요약</b> — 닫힌 구간은 롤업에서, 양 끝의 잘린 구간은 원본에서 온다.
 *       소스가 둘인데 결과는 하나여야 한다.</li>
 * </ul>
 *
 * <p><b>정밀도</b> — 롤업의 {@code avg_value} 는 {@code DECIMAL(10,4)} 라 저장 시 반올림된다.
 * 거기서 복원한 합은 버킷당 최대 {@code 0.00005 × sample_count} 만큼 어긋난다.
 * 그러나 <b>평균을 낼 때 같은 크기의 개수로 나누므로 평균의 오차는 5e-5 를 넘지 않는다.</b>
 * 수온·pH 표시 자릿수 기준으로 무해하다.
 *
 * @param sum   값의 합. 비어 있으면 {@link BigDecimal#ZERO}
 * @param count 표본 수
 * @param min   최솟값. 비어 있으면 {@code null}
 * @param max   최댓값. 비어 있으면 {@code null}
 */
public record Aggregate(BigDecimal sum, long count, BigDecimal min, BigDecimal max) {

    /**
     * 평균을 낼 때 쓰는 소수 자릿수.
     *
     * <p>{@code sensor_reading.value} 와 롤업 컬럼이 모두 {@code DECIMAL(10,4)} 라 4 로 맞춘다.
     * 더 늘려도 없는 정밀도를 지어낼 뿐이다.
     */
    private static final int AVERAGE_SCALE = 4;

    /** 표본이 하나도 없는 상태. <b>0 이 아니라 "없음" 이다</b> — 평균은 {@code null} 이 된다. */
    public static final Aggregate EMPTY = new Aggregate(BigDecimal.ZERO, 0L, null, null);

    /**
     * DB 집계 결과로 만든다. {@code SUM()}·{@code MIN()}·{@code MAX()} 는 대상 행이 없으면
     * {@code null} 을 돌려주므로 그 경우를 {@link #EMPTY} 로 정규화한다.
     */
    public static Aggregate of(BigDecimal sum, long count, BigDecimal min, BigDecimal max) {
        if (count <= 0 || sum == null) {
            return EMPTY;
        }
        return new Aggregate(sum, count, min, max);
    }

    public boolean isEmpty() {
        return count <= 0;
    }

    /**
     * 다른 조각과 합친다. 원본이든 롤업이든 출처를 가리지 않는다.
     *
     * <p>빈 조각은 무시한다 — 데이터가 없는 구간이 섞여도 {@code min}/{@code max} 가
     * {@code null} 로 오염되지 않는다. 지금 대부분의 센서가 실제로 빈 상태라 이 경로가 자주 탄다.
     */
    public Aggregate merge(Aggregate other) {
        if (other == null || other.isEmpty()) {
            return this;
        }
        if (isEmpty()) {
            return other;
        }
        return new Aggregate(
                sum.add(other.sum),
                count + other.count,
                min.min(other.min),
                max.max(other.max));
    }

    /**
     * 가중평균. <b>표본이 없으면 {@code null} 이다 — 0 이 아니다.</b>
     *
     * <p>0 을 돌려주면 "수온이 0도" 로 읽힌다. 값이 없다는 사실은 값으로 표현하면 안 된다.
     */
    public BigDecimal average() {
        if (isEmpty()) {
            return null;
        }
        return sum.divide(BigDecimal.valueOf(count), AVERAGE_SCALE, RoundingMode.HALF_UP);
    }
}
