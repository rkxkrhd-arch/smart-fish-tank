package com.smartfishtank.graph.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 부분 집계 합성 규칙.
 *
 * <p>이 클래스가 지켜야 할 문장은 둘이다.
 * <ul>
 *   <li><b>없음은 0 이 아니다.</b> 표본이 없으면 평균은 {@code null} 이어야 한다.
 *       0 을 돌려주면 화면에 "수온 0도" 가 뜬다 — 지금 pH·암모니아·염도가 실제로 0건이라
 *       이게 예외 경로가 아니라 <b>기본 경로</b>다.</li>
 *   <li><b>평균끼리 더하면 안 된다.</b> 버킷마다 표본 수가 다르므로 가중평균이어야 한다.
 *       Pico 가 5~10분씩 끊겨 표본 수가 실제로 들쭉날쭉하다.</li>
 * </ul>
 */
class AggregateTest {

    @Test
    @DisplayName("표본이 없으면 EMPTY 이고 평균은 null 이다 — 0 이 아니다")
    void emptyHasNullAverage() {
        assertThat(Aggregate.EMPTY.isEmpty()).isTrue();
        assertThat(Aggregate.EMPTY.count()).isZero();
        assertThat(Aggregate.EMPTY.average()).isNull();
        assertThat(Aggregate.EMPTY.min()).isNull();
        assertThat(Aggregate.EMPTY.max()).isNull();
    }

    @Test
    @DisplayName("DB 집계가 행을 못 찾아 null·0 을 돌려주면 EMPTY 로 정규화된다")
    void dbNullsBecomeEmpty() {
        // SUM()·MIN()·MAX() 는 대상 행이 없으면 null 이고 COUNT(*) 만 0 이다.
        assertThat(Aggregate.of(null, 0, null, null)).isEqualTo(Aggregate.EMPTY);
        assertThat(Aggregate.of(new BigDecimal("10"), 0, null, null)).isEqualTo(Aggregate.EMPTY);
    }

    @Test
    @DisplayName("빈 조각을 합쳐도 min·max 가 null 로 오염되지 않는다")
    void mergingEmptyKeepsBounds() {
        Aggregate real = Aggregate.of(new BigDecimal("60"), 3,
                new BigDecimal("18"), new BigDecimal("24"));

        assertThat(real.merge(Aggregate.EMPTY)).isEqualTo(real);
        assertThat(Aggregate.EMPTY.merge(real)).isEqualTo(real);
        assertThat(Aggregate.EMPTY.merge(Aggregate.EMPTY).average()).isNull();
    }

    @Test
    @DisplayName("표본 수가 다르면 가중평균과 단순평균이 갈라진다 — 롤업 실측값 24.40 vs 26.50")
    void weightedAverageDiffersFromNaive() {
        // 실제 롤업 검증에서 나온 구성이다.
        //   01시 버킷 3건 평균 22.0  (20·22·24)
        //   02시 버킷 1건 평균 30.0
        // 단순평균은 (22+30)/2 = 26.50 이고 가중평균은 (66+30)/4 = 24.00 이다.
        // 실측에서는 01시에 26.0 이 한 건 더 들어와 4건 평균 23.0 이었고 가중 24.40 이 나왔다.
        Aggregate 앞버킷 = Aggregate.of(new BigDecimal("92"), 4,
                new BigDecimal("20"), new BigDecimal("26"));   // 20+22+24+26 = 92, 평균 23.0
        Aggregate 뒷버킷 = Aggregate.of(new BigDecimal("30"), 1,
                new BigDecimal("30"), new BigDecimal("30"));   // 평균 30.0

        Aggregate 합 = 앞버킷.merge(뒷버킷);

        assertThat(합.count()).isEqualTo(5);
        assertThat(합.average()).isEqualByComparingTo("24.4000");

        BigDecimal 단순평균 = new BigDecimal("23.0").add(new BigDecimal("30.0"))
                .divide(new BigDecimal("2"));
        assertThat(합.average())
                .as("단순평균 %s 을 쓰면 표본이 적은 버킷이 과대 대표된다", 단순평균)
                .isNotEqualByComparingTo(단순평균);
    }

    @Test
    @DisplayName("합치는 순서가 달라도 결과가 같다 — 소스가 롤업·원본 셋으로 갈라져도 안전하다")
    void mergeIsAssociative() {
        Aggregate a = Aggregate.of(new BigDecimal("10"), 1, new BigDecimal("10"), new BigDecimal("10"));
        Aggregate b = Aggregate.of(new BigDecimal("40"), 2, new BigDecimal("15"), new BigDecimal("25"));
        Aggregate c = Aggregate.of(new BigDecimal("9"), 3, new BigDecimal("2"), new BigDecimal("4"));

        assertThat(a.merge(b).merge(c)).isEqualTo(a.merge(b.merge(c)));
        assertThat(c.merge(a).merge(b).average()).isEqualByComparingTo(a.merge(b).merge(c).average());
    }

    @Test
    @DisplayName("min·max 는 합이 아니라 양쪽 극값을 취한다")
    void mergeKeepsExtremes() {
        Aggregate a = Aggregate.of(new BigDecimal("10"), 1, new BigDecimal("10"), new BigDecimal("10"));
        Aggregate b = Aggregate.of(new BigDecimal("40"), 2, new BigDecimal("15"), new BigDecimal("25"));

        Aggregate 합 = a.merge(b);

        assertThat(합.min()).isEqualByComparingTo("10");
        assertThat(합.max()).isEqualByComparingTo("25");
    }
}
