package com.smartfishtank.sensor.domain;

import java.math.BigDecimal;
import java.util.Optional;

/**
 * 수위 등급별 염도 3값. {@code tank_setting} 의 세 컬럼에 굳혀 두는 값이다
 * ({@code S15P11E205-271}).
 *
 * <h2>왜 3값인가</h2>
 *
 * <p>염도 센서가 없다. 수위 접점 두 개가 만드는 상태가 셋뿐이라
 * ({@link TankLevelState}) 염도도 <b>정확히 세 값만</b> 가진다. 연속값이 아니라 3단 계단이다.
 *
 * <pre>
 * NORMAL   두 접점 모두 잠김      × 1.0000   = 기준 염도 그대로
 * CAUTION  위 접점만 노출         × 1.2211
 * DANGER   아래 접점도 노출       × 1.3488
 * </pre>
 *
 * <p>배수는 {@link WaterLevelGeometry} 의 접점 높이에서 나온다. 여기에 숫자를 박지 않고
 * {@link SalinityCalculator} 를 통과시키는 이유가 그것이다 — <b>물리는 한 곳에만 있어야 한다.</b>
 * 실측이 와서 높이가 바뀌면 이 클래스는 고칠 것이 없다.
 *
 * <h2>🔴 이 값을 DB 에 저장한다 — 파생값이 정본 옆에 앉는다</h2>
 *
 * <p>입력은 {@code baseline_salinity} 하나인데 여기서 나온 3값이 같은 행에 나란히 저장된다.
 * 즉 <b>정본이 둘</b>이고, 한쪽만 고치면 조용히 어긋난다. 그래서 쓰는 곳을 하나로 묶었다 —
 * {@code TankBaselineRepository.upsertBaselineFromSg} 가 기준값과 3값을 <b>같은 UPDATE 로</b>
 * 쓴다. 기준 염도를 바꾸는 경로(온보딩 · 염도 수정 API)가 둘 다 그 메서드를 지나므로
 * 갱신을 빠뜨릴 자리가 없다.
 *
 * <p>⚠️ 남는 위험은 하나다 — {@link WaterLevelGeometry} 의 높이 상수가 바뀌면
 * <b>이미 저장된 3값이 낡는다.</b> 이 비용을 감수하고 컬럼으로 가기로 한 것이 2026-08-05 결정이다.
 *
 * <p>🔴 <b>그때 백필 마이그레이션을 쓰지 마라 — 순서로 해결한다.</b> {@code upsertBaselineFromSg}
 * 가 저장 시점에 상수로 3값을 <b>다시 계산</b>하므로, 상수를 바꿔 배포한 뒤 기준 염도를 다시
 * PUT 하면 새 상수로 굳는다.
 *
 * <pre>
 * ✅ 상수 교체 → 배포 → 기준 염도 PUT   3값이 자동으로 새 상수로 계산된다
 * ❌ 기준 염도 PUT → 상수 교체          낡은 상수로 굳는다 → 그제서야 백필이 필요해진다
 * </pre>
 *
 * <p>2026-08-06 실측 반영(S15P11E205-277)이 이 순서로 처리됐다. 마이그레이션은 만들지 않았다.
 */
public record SalinityGrades(BigDecimal normal, BigDecimal caution, BigDecimal danger) {

    /**
     * 기준 염도(ppt)에서 세 값을 만든다.
     *
     * <p>세 등급 중 <b>하나라도 산출되지 않으면 통째로 비운다.</b> 일부만 채우면
     * "이 어항은 주의 구간에서만 염도를 모른다" 는 상태가 생기고, 그건 조회하는 쪽에서
     * 등급마다 다르게 방어해야 한다는 뜻이다. 셋은 같은 기준값에서 같은 식으로 나오므로
     * 하나가 실패하면 나머지도 믿을 근거가 없다.
     *
     * @param baselinePpt 기준 염도. <b>ppt 다</b> — SG 를 넣으면 판정이 무증상으로 망가진다
     * @return 기준값이 없거나 0 이하면 {@code Optional.empty()}
     */
    public static Optional<SalinityGrades> of(BigDecimal baselinePpt) {
        BigDecimal normal = at(baselinePpt, TankLevelState.NORMAL);
        BigDecimal caution = at(baselinePpt, TankLevelState.CAUTION);
        BigDecimal danger = at(baselinePpt, TankLevelState.DANGER);

        if (normal == null || caution == null || danger == null) {
            return Optional.empty();
        }
        return Optional.of(new SalinityGrades(normal, caution, danger));
    }

    /**
     * DB 에서 읽은 세 값으로 만든다. <b>다시 계산하지 않는다.</b>
     *
     * <p>읽을 때 계산하면 저장해 둔 의미가 사라지고, 저장값과 계산값이 다를 때
     * 어느 쪽이 화면에 나가는지가 호출 순서로 정해진다.
     *
     * @return 셋 중 하나라도 {@code null} 이면 {@code Optional.empty()} —
     *         {@link #of} 가 통째로 채우거나 통째로 비우므로 부분 저장은 정상 상태가 아니다
     */
    public static Optional<SalinityGrades> ofStored(BigDecimal normal, BigDecimal caution,
                                                    BigDecimal danger) {
        if (normal == null || caution == null || danger == null) {
            return Optional.empty();
        }
        return Optional.of(new SalinityGrades(normal, caution, danger));
    }

    /**
     * 수위 등급에 해당하는 염도.
     *
     * @return 등급이 {@code null} 이면 {@code null} — 호출자는 <b>SALINITY 행을 만들지 않는다</b>.
     *         0 이나 기준값으로 대신 채우면 그 숫자가 판정을 타고 푸시까지 나간다
     */
    public BigDecimal at(TankLevelState state) {
        if (state == null) {
            return null;
        }
        return switch (state) {
            case NORMAL -> normal;
            case CAUTION -> caution;
            case DANGER -> danger;
        };
    }

    /** 물리는 {@link SalinityCalculator} 에만 있다. 배수를 여기 복사하지 마라. */
    private static BigDecimal at(BigDecimal baselinePpt, TankLevelState state) {
        return SalinityCalculator.estimatePpt(baselinePpt, state).orElse(null);
    }
}
