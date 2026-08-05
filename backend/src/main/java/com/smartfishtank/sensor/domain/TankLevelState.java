package com.smartfishtank.sensor.domain;

import com.smartfishtank.alert.domain.Stage;
import com.smartfishtank.alert.domain.WaterGrade;
import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * 수위 접점 두 개의 조합 → 어항 수위 등급. <b>물리 판정의 유일한 정본이다.</b>
 *
 * <h2>어느 접점이 위인가 — 이름과 반대다</h2>
 *
 * <pre>
 * tankNormal   (GP8)  <b>위</b> 센서
 * tankAbnormal (GP9)  <b>아래</b> 센서
 * true = 물에 닿아 있음 · false = 물이 없음
 * </pre>
 *
 * <p>🔴 <b>이름이 위치를 말하지 않는다.</b> {@code tankNormal} 이 "정상" 이라는 뜻이라
 * 아래 접점처럼 읽히지만 위에 달려 있다. 2026-08-05 사용자 확정 사실이고,
 * 그전까지 우리 코드는 두 인자를 반대로 받아 <b>정상을 과수위로, 주의를 센서 고장으로</b>
 * 기록하고 있었다. 이름만 보고 순서를 다시 바꾸지 마라.
 *
 * <h2>등급은 셋이다 — 방향 어휘가 아니다</h2>
 *
 * <pre>
 * 위    아래   등급       뜻                        전체 이력(3021건)
 * ─────────────────────────────────────────────────────────────────
 * 닿음  닿음   NORMAL    기준 수위 이상             894
 * 마름  닿음   CAUTION   위만 노출 — 물이 줄었다     1148
 * 마름  마름   DANGER    아래도 노출 — 많이 줄었다    813
 * 닿음  마름   DANGER    ← 페일세이프. 아래를 믿는다   166
 * </pre>
 *
 * <p>{@code OVERFILL} 이 없는 것은 <b>넘침을 감지할 접점이 없기 때문</b>이다. 두 접점이 모두
 * 닿은 것이 정상의 정의이고, 그 위로는 구별할 수단이 없다. {@code -219} 에서 GP12 가
 * {@code low-level freshwater refill pump}(저수위 담수 보충)로 바뀌며 배수 동작도 펌웨어에서
 * 사라졌다 — HW 는 과수위에 아무 일도 하지 않는다. 방향 어휘를 되살리지 마라.
 *
 * <h2>🔴 네 번째 조합에 페일세이프를 쓰는 이유</h2>
 *
 * <p>"위는 물에 닿았는데 아래는 마름" 은 물리적으로 성립할 수 없다. 물이 아래를 채우지 않고
 * 위에만 있을 수는 없다. 그런데 <b>전체 이력에서 166건(5%) 실제로 관측된다</b> — 즉 두 센서
 * 중 하나가 고장난 상태다.
 *
 * <p>둘 중 어느 쪽을 믿느냐로 결과가 갈린다.
 *
 * <pre>
 * 위를 믿으면    물이 위까지 차 있다  → NORMAL
 * 아래를 믿으면   물이 아래에도 없다   → DANGER
 * </pre>
 *
 * <p><b>아래를 믿는다.</b> 두 오류의 대가가 대칭이 아니다 — 거짓 경보는 사용자가 확인하고
 * 넘기면 끝이지만, <b>마른 어항을 정상으로 보고하면 물고기가 죽는다.</b> 되돌릴 수 없는 쪽을
 * 피하는 것이 페일세이프다. 그래서 판정 규칙이 "아래가 마르면 무조건 위험" 한 줄로 시작한다.
 *
 * <p>별도의 {@code FAULT} 값을 두지 않는 것도 같은 이유다. 예전에는 이 조합을 {@code FAULT} 로
 * 두고 <b>염도 산출을 건너뛰었는데</b>, 그러면 센서가 고장난 어항에서 값이 조용히 사라진다 —
 * 아무 신호도 없는 상태가 가장 나쁘다. 고장은 <b>진단의 문제</b>이고 등급은 <b>안전의 문제</b>라
 * 한 enum 에 섞지 않는다. (고장 진단은 {@code SENSOR_FAULT} 알림 계열의 몫이다)
 *
 * <h2>이 enum 이 저장 코드의 정본이다</h2>
 *
 * <p>{@code sensor_reading.value} 의 숫자와 이 등급을 잇는 곳은 {@link #levelCode()}·
 * {@link #ofLevelCode(BigDecimal)} 뿐이다. {@code TelemetryMapper} 가 그 변환을 자기 안에
 * 한 벌 더 갖고 있었고, 그래서 2026-08-02 에 네 조합 중 둘이 뒤집힌 사고가 났다
 * (S15P11E205-232). 규칙이 두 벌이면 반드시 한쪽만 고친다.
 *
 * <p>🔴 <b>이 왕복이 수위 알림 전이 판정의 입력이다.</b> 수위 알림은 값이 아니라 <b>등급이
 * 바뀔 때</b> 나가고({@code SensorJudge}), 그 등급을 되찾는 유일한 길이 저장된 코드다.
 */
public enum TankLevelState {

    /** 아래도 노출됐다. 물이 많이 줄었다. <b>고장 의심 조합도 여기로 온다</b>(페일세이프). */
    DANGER,

    /** 위만 노출됐다. 두 접점 사이 — 물이 줄기 시작했다. */
    CAUTION,

    /** 두 접점 모두 물에 닿아 있다. 기준 수위 이상. */
    NORMAL;

    /**
     * 접점 두 개 → 등급.
     *
     * <p>🔴 <b>파라미터 이름을 접점 이름({@code tankNormal}/{@code tankAbnormal})으로 바꾸지 마라.</b>
     * 그 이름이 위치를 반대로 말해서 사고가 났다. 여기서는 <b>위/아래</b>로만 부른다.
     *
     * @param upperWet 위 센서가 물에 닿았나 — payload 의 {@code waterLevel.tankNormal}
     * @param lowerWet 아래 센서가 물에 닿았나 — payload 의 {@code waterLevel.tankAbnormal}
     */
    public static TankLevelState of(boolean upperWet, boolean lowerWet) {
        // 아래가 마르면 무조건 위험이다. 위가 닿았다고 나오면 그건 센서 고장이고,
        // 고장을 정상으로 흘리는 것보다 위험으로 흘리는 쪽이 되돌릴 수 있다(클래스 javadoc).
        if (!lowerWet) {
            return DANGER;
        }
        return upperWet ? NORMAL : CAUTION;
    }

    /**
     * 판정 등급으로 옮긴다. <b>이 매핑 하나만 새로 만들고 나머지는 기존 변환을 태운다.</b>
     *
     * <p>{@link WaterGrade} 를 거치는 이유는 그쪽에 이미 {@code severity()}·{@code abnormal()} 과
     * {@code Stage.of} 가 붙어 있어서다. 여기서 {@code Severity}·{@code Stage} 매핑을 각각 새로
     * 쓰면 <b>수위만 다른 규칙을 갖는 축이 세 개</b> 생기고, 그중 하나는 반드시 어긋난다.
     *
     * <p>3 → 3 이라 잃는 정보가 없다. 수온·pH 가 같은 등급 집합을 쓰므로
     * 알림 문구와 심각도가 저절로 같은 규칙을 따른다 — 수위만 특별한 문구를 만들지 않는다.
     */
    public WaterGrade grade() {
        return switch (this) {
            case NORMAL -> WaterGrade.NORMAL;
            case CAUTION -> WaterGrade.WARNING;
            case DANGER -> WaterGrade.CRITICAL;
        };
    }

    /** 알림을 보낼 등급인가. {@code NORMAL} 은 이상치가 아니다. */
    public boolean abnormal() {
        return this != NORMAL;
    }

    /**
     * 화면 표시 등급. <b>수위와 염도 카드가 같은 값을 받는 근거다.</b>
     *
     * <p>염도는 이 등급에서 파생된 값이라({@code SalinityCalculator}) 등급을 따로 계산하면
     * 두 카드가 다른 말을 한다 — 도감 범위로 재면 {@code CAUTION} 수위의 염도가 "위험" 으로
     * 나오는 구간이 실제로 있다. 원인이 하나면 등급도 하나여야 한다.
     */
    public Stage stage() {
        return Stage.of(grade());
    }

    /**
     * {@code sensor_reading.value} 에 저장하는 코드. <b>오름차순이 수위 오름차순이다.</b>
     *
     * <p>예전 코드는 {@code LOW=0 · NORMAL=1 · OVERFILL=2 · FAULT=9} 였고 9 때문에 대소 비교가
     * 성립하지 않았다. 등급이 셋으로 정리되면서 그 예외가 없어졌으니 <b>정렬·비교에 써도 된다.</b>
     */
    public int levelCode() {
        return switch (this) {
            case DANGER -> 0;
            case CAUTION -> 1;
            case NORMAL -> 2;
        };
    }

    /**
     * 저장된 코드 → 등급. {@link #levelCode()} 의 역이다.
     *
     * <p>{@code BigDecimal} 을 받는 이유는 호출자가 {@code sensor_reading.value}
     * ({@code DECIMAL(10,4)})를 그대로 넘기기 때문이다. {@code 1.0000} 과 {@code 1} 이
     * 같은 등급이어야 하므로 스케일을 없애고 정수로 본다.
     *
     * <h2>🔴 옛 행을 읽을 때 무엇이 맞고 무엇이 틀리나 (2026-08-05)</h2>
     *
     * <p>접점 순서가 뒤집힌 채로 쌓인 행이 3021건 있다. 코드를 재배치한 결과 <b>대부분이
     * 저절로 맞아진다.</b>
     *
     * <pre>
     * 옛 HIGH=2         → NORMAL     894건  ✅ 맞다
     * 옛 LOW=0          → DANGER     813건  ✅ 맞다
     * 옛 SENSOR_FAULT=9 → null      1148건  ⚠️ 모르는 코드로 빠진다(실제로는 CAUTION)
     * 옛 NORMAL=1       → CAUTION    166건  ❌ 실제로는 DANGER(페일세이프 조합)
     * </pre>
     *
     * <p>마이그레이션으로 고치지 않기로 했다 — Flyway 는 다른 티켓이 소유하고, 알림은 Redis
     * 상태만 보고 그래프는 최근 구간이라 옛 행의 영향이 짧다. <b>고치기로 결정되면 순서가
     * 함정이다</b> — {@code 1 → 0} 을 먼저 실행하면 {@code 9 → 1} 이 만든 행까지 다시 0 으로
     * 끌려간다. {@code 9 → 1} 보다 {@code 1 → 0} 을 <b>먼저</b> 해야 한다.
     *
     * @return 모르는 코드거나 {@code null} 이면 {@code null}. <b>예외를 던지지 않는다</b> —
     *         이 값은 MQTT 콜백 스레드에서 판정 도중에 읽히고, 거기서 던지면
     *         Paho 가 연결을 끊어 그 뒤로 아무 센서값도 들어오지 않는다
     */
    public static TankLevelState ofLevelCode(BigDecimal value) {
        if (value == null) {
            return null;
        }
        int code = value.setScale(0, RoundingMode.HALF_UP).intValue();
        for (TankLevelState state : values()) {
            if (state.levelCode() == code) {
                return state;
            }
        }
        return null;
    }
}
