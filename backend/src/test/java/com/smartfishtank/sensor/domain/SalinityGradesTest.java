package com.smartfishtank.sensor.domain;

import java.math.BigDecimal;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 수위 등급별 염도 3값 (S15P11E205-271).
 *
 * <p>{@code tank_setting} 의 세 컬럼에 굳혀 두는 값이라, 여기가 틀리면
 * <b>DB 에 잘못된 숫자가 남고 telemetry 가 그걸 그대로 읽는다.</b> 계산이 매 메시지마다
 * 일어나던 시절에는 코드를 고치면 다음 메시지부터 맞아졌지만, 이제는 기준 염도를
 * 다시 저장하기 전까지 낡은 값이 살아 있다.
 */
@DisplayName("염도 3값")
class SalinityGradesTest {

    /** SG 1.023 을 ppt 로 환산한 값. 온보딩 기본값이 실제로 이 값으로 저장된다. */
    private static final BigDecimal BASELINE = new BigDecimal("30.5600");

    @Nested
    @DisplayName("계산")
    class 계산 {

        /**
         * 🔴 이 세 숫자가 이 티켓의 계약이다 (S15P11E205-277 · 2026-08-06 HW 실측).
         * 접점 높이(21.5 · 26.0)와 baseline 수위(29.0)에서 나온다.
         *
         * <pre>
         * NORMAL   30.56 × 29.0 / 29.00 = 30.5600
         * CAUTION  30.56 × 29.0 / 23.75 = 37.3154
         * DANGER   30.56 × 29.0 / 21.50 = 41.2205
         * </pre>
         *
         * <p>⚠️ 상수가 또 바뀌면 이 기대값도 함께 바뀐다. 그때 <b>백필 마이그레이션을 만들지
         * 마라</b> — 배포 후 기준 염도를 다시 PUT 하면 {@code upsertBaselineFromSg} 가 새 상수로
         * 재계산한다({@link SalinityGrades} 참조).
         */
        @Test
        @DisplayName("기준 30.5600 ppt → 30.5600 · 37.3154 · 41.2205")
        void 기준값에서_세_값이_나온다() {
            SalinityGrades grades = SalinityGrades.of(BASELINE).orElseThrow();

            assertThat(grades.normal()).isEqualByComparingTo("30.5600");
            assertThat(grades.caution()).isEqualByComparingTo("37.3154");
            assertThat(grades.danger()).isEqualByComparingTo("41.2205");
        }

        /**
         * 🔴 이 계층이 지켜야 하는 계약이다 — {@code NORMAL} 의 대표 높이가 {@code h0} 라서
         * 성립한다({@code WaterLevelGeometry.representativeHeightCm} 의 A안).
         *
         * <p>⚠️ 2026-08-06 실측 전에는 {@code BASELINE_LEVEL_CM} 이 위 접점과 <b>같아서</b>
         * 성립했다. 실측으로 baseline 이 3.0cm 더 높다는 것이 확인돼 그 불변식은 깨졌지만,
         * 계약은 대표 높이 선택으로 옮겨가 그대로 지켜진다. <b>두 상수를 다시 같게 맞춰서
         * 이 테스트를 통과시키지 마라.</b>
         */
        @Test
        @DisplayName("🔴 정상 등급의 염도는 정확히 기준 염도다")
        void 정상은_기준값_그대로다() {
            SalinityGrades grades = SalinityGrades.of(BASELINE).orElseThrow();

            assertThat(grades.normal()).isEqualByComparingTo(BASELINE);
        }

        /** 물이 줄수록 소금이 남아 농도가 올라간다. 반대 방향은 물리적으로 없다. */
        @Test
        @DisplayName("🔴 정상 < 주의 < 위험 — 물이 줄수록 염도가 올라간다")
        void 물이_줄수록_염도가_올라간다() {
            SalinityGrades grades = SalinityGrades.of(BASELINE).orElseThrow();

            assertThat(grades.normal()).isLessThan(grades.caution());
            assertThat(grades.caution()).isLessThan(grades.danger());
        }

        /**
         * 저장 컬럼이 {@code DECIMAL(10,4)} 이고 {@code sensor_reading.value} 도 같다.
         * 자리수가 어긋나면 저장할 때 잘려서 <b>앱이 계산한 값과 DB 값이 달라진다.</b>
         */
        @Test
        @DisplayName("소수 4자리다 — DECIMAL(10,4) 와 같아야 한다")
        void 자리수가_넷이다() {
            SalinityGrades grades = SalinityGrades.of(BASELINE).orElseThrow();

            assertThat(grades.normal().scale()).isEqualTo(4);
            assertThat(grades.caution().scale()).isEqualTo(4);
            assertThat(grades.danger().scale()).isEqualTo(4);
        }

        /**
         * 물리는 {@link SalinityCalculator} 에만 있어야 한다. 배수를 복사해 두면
         * 접점 높이가 바뀔 때 한쪽만 고치는 사고가 난다.
         */
        @Test
        @DisplayName("SalinityCalculator 와 같은 값이다 — 배수를 복사해 두지 않았다")
        void 계산기와_같은_값이다() {
            SalinityGrades grades = SalinityGrades.of(BASELINE).orElseThrow();

            for (TankLevelState state : TankLevelState.values()) {
                assertThat(grades.at(state))
                        .as("%s 등급", state)
                        .isEqualByComparingTo(
                                SalinityCalculator.estimatePpt(BASELINE, state).orElseThrow());
            }
        }
    }

    @Nested
    @DisplayName("값이 없을 때")
    class 값이_없을_때 {

        /**
         * 🔴 0 이나 기본값으로 채우지 않는다. 채우면 그 숫자가 판정을 타고 푸시까지 나간다 —
         * {@code TankBaselineRepository.findBaselineSalinityPpt} 가 같은 이유로 NULL 을 걸러낸다.
         */
        @Test
        @DisplayName("기준값이 null 이면 비운다")
        void null_이면_비운다() {
            assertThat(SalinityGrades.of(null)).isEmpty();
        }

        @Test
        @DisplayName("기준값이 0 이하면 비운다 — 물리적으로 성립하지 않는다")
        void 영이하면_비운다() {
            assertThat(SalinityGrades.of(BigDecimal.ZERO)).isEmpty();
            assertThat(SalinityGrades.of(new BigDecimal("-1"))).isEmpty();
        }

        /**
         * 부분 저장은 정상 상태가 아니다. {@link SalinityGrades#of} 가 통째로 채우거나
         * 통째로 비우므로, 셋 중 하나만 비어 있다면 그건 누가 컬럼을 따로 건드린 것이다.
         */
        @Test
        @DisplayName("🔴 저장값 셋 중 하나라도 비면 통째로 비운다 — 부분 저장은 정상이 아니다")
        void 부분_저장은_거부한다() {
            BigDecimal 값 = new BigDecimal("30.5600");

            assertThat(SalinityGrades.ofStored(null, 값, 값)).isEmpty();
            assertThat(SalinityGrades.ofStored(값, null, 값)).isEmpty();
            assertThat(SalinityGrades.ofStored(값, 값, null)).isEmpty();
        }

        @Test
        @DisplayName("등급이 null 이면 값도 null 이다 — 호출자가 SALINITY 행을 건너뛴다")
        void 등급이_null_이면_값도_null() {
            SalinityGrades grades = SalinityGrades.of(BASELINE).orElseThrow();

            assertThat(grades.at(null)).isNull();
        }
    }

    @Nested
    @DisplayName("저장·복원")
    class 저장_복원 {

        /**
         * DB 에서 읽은 값을 <b>다시 계산하지 않는다.</b> 계산하면 저장해 둔 의미가 사라지고,
         * 접점 높이가 바뀐 뒤 저장값과 계산값 중 어느 쪽이 나가는지가 호출 순서로 정해진다.
         */
        @Test
        @DisplayName("🔴 저장된 값을 그대로 돌려준다 — 읽으면서 다시 계산하지 않는다")
        void 저장값을_그대로_쓴다() {
            // 계산식으로는 나올 수 없는 숫자를 넣는다. 다시 계산한다면 이 값이 덮인다.
            SalinityGrades grades = SalinityGrades.ofStored(
                    new BigDecimal("1.0000"), new BigDecimal("2.0000"),
                    new BigDecimal("3.0000")).orElseThrow();

            assertThat(grades.at(TankLevelState.NORMAL)).isEqualByComparingTo("1.0000");
            assertThat(grades.at(TankLevelState.CAUTION)).isEqualByComparingTo("2.0000");
            assertThat(grades.at(TankLevelState.DANGER)).isEqualByComparingTo("3.0000");
        }

        @Test
        @DisplayName("계산한 값을 저장했다 읽으면 같다 — 왕복이 손실 없다")
        void 왕복이_손실없다() {
            SalinityGrades 계산 = SalinityGrades.of(BASELINE).orElseThrow();

            Optional<SalinityGrades> 복원 = SalinityGrades.ofStored(
                    계산.normal(), 계산.caution(), 계산.danger());

            assertThat(복원).contains(계산);
        }
    }
}
