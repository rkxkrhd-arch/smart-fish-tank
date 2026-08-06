package com.smartfishtank.sensor.domain;

import com.smartfishtank.alert.domain.Stage;
import com.smartfishtank.alert.domain.ThresholdBand;
import java.math.BigDecimal;

/**
 * 산출한 염도 한 건. <b>값과 등급을 같이 들고 다닌다.</b>
 *
 * <h2>왜 값만으로 부족한가</h2>
 *
 * <p>앱은 {@code SALINITY_BAND}(SG 1.021 / 1.024 / 1.026 / 1.028)를 갖고 있고 그건 5단계다.
 * 그런데 우리 값은 수위 접점이 두 개뿐이라 <b>세 등급짜리 계단</b>이다. {@code stage} 를 주지
 * 않으면 앱이 세 등급짜리 추정치를 5단계 밴드에 밀어넣게 되고, 그 순간 <b>앱과 서버가 서로
 * 다른 임계값을 갖는다.</b> 등급 정본은 백엔드다.
 *
 * <p>그래서 FE 에 "stage 도 함께 싣겠다" 고 약속했다. 이 레코드가 그 약속의 형태다.
 *
 * <h2>단위가 둘인 이유</h2>
 *
 * <pre>
 * ppt   판정·저장의 축. 구간이 marine_species(26.60~33.20 ppt)에서 온다
 * sg    표시의 축. 앱 카드 관례가 SG 다
 * </pre>
 *
 * <p>🔴 <b>{@code sg} 를 저장·집계에 쓰지 마라.</b> {@code sensor_reading} 과 도감 범위가 ppt 라
 * 축이 갈라진다. 여기서 두 값을 같이 들고 다니는 것은 <b>변환 지점을 하나로 못박기 위해서</b>다 —
 * 호출자가 각자 변환하면 그중 하나는 반드시 축을 헷갈린다. 근거는 {@link SalinityUnits} 에 있다.
 *
 * <h2>이 값은 언제나 추정치다</h2>
 *
 * <p>타입 이름이 그 사실을 들고 있어 별도 플래그를 두지 않는다. MQTT payload 의
 * {@code estimated: true} 와 {@code sensor_reading.status='ESTIMATED'} 는 <b>이 타입에서
 * 나온 값이면 참</b>이라, 필드로 만들면 거짓이 될 수 있는 자리만 하나 늘어난다.
 *
 * @param ppt        추정 염도(ppt). 저장·판정에 쓰는 값
 * @param sg         같은 값을 비중으로 환산한 것. <b>표시 전용</b>
 * @param stage      화면 표시 등급. <b>수위 등급에서 온다</b>({@link TankLevelState#stage()}).
 *                   수위를 모르면 {@code null} 이다 — 모르는 것을 {@code NORMAL} 로 지어내지 않는다
 * @param levelState 이 값을 만든 수위 상태. 오차의 방향이 여기 달려 있다
 *                   ({@link WaterLevelGeometry#representativeHeightCm})
 */
public record SalinityEstimate(BigDecimal ppt,
                               BigDecimal sg,
                               Stage stage,
                               TankLevelState levelState) {

    /**
     * ppt 값에 표시 단위와 등급을 붙인다.
     *
     * <h2>🔴 2026-08-05 판정 축 교체 (S15P11E205-258)</h2>
     *
     * <p>{@code stage} 를 <b>수위 등급에서 가져온다.</b> 예전에는 {@code ThresholdBand.classify}
     * (도감 범위)로 판정했는데, 접점 순서를 바로잡고 나니 두 축이 어긋나는 것이 드러났다 —
     * 수위가 {@code CAUTION} 인 구간의 염도(37.3154 ppt)가 도감 여유폭 상한 35.20 을 넘어
     * <b>같은 사건에서 수위 카드는 주의, 염도 카드는 위험</b>을 말한다.
     *
     * <p>염도는 수위에서 역산한 값이라 원인이 하나뿐이다. 원인이 하나면 등급도 하나여야 한다.
     * 그래서 {@link TankLevelState#stage()} 를 정본으로 둔다.
     *
     * <p>도감 범위를 버리는 것이 아깝지 않은 이유가 하나 더 있다 — {@code marine_species} 44종의
     * 환경 범위가 <b>전부 같아서</b> 교집합에 판별력이 없다(별 티켓으로 기록됨). 어종을 바꿔도
     * 염도 등급이 변하지 않는 기준이었다.
     *
     * @param band 지금은 쓰지 않는다. <b>파라미터를 지우지 않는 이유</b> — 도감 범위가 어종별로
     *             갈라지는 날 다시 필요하고, 그때 호출부를 찾아 인자를 되살리는 것보다
     *             여기 남겨 두는 편이 그 계획을 눈에 보이게 한다. {@code null} 을 넘겨도 된다
     */
    public static SalinityEstimate of(BigDecimal ppt, TankLevelState levelState, ThresholdBand band) {
        return new SalinityEstimate(
                ppt,
                SalinityUnits.toSg(ppt),
                levelState == null ? null : levelState.stage(),
                levelState);
    }
}
