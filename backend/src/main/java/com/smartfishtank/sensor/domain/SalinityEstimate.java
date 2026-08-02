package com.smartfishtank.sensor.domain;

import com.smartfishtank.alert.domain.Stage;
import com.smartfishtank.alert.domain.ThresholdBand;
import java.math.BigDecimal;

/**
 * 산출한 염도 한 건. <b>값과 판정을 같이 들고 다닌다.</b>
 *
 * <h2>왜 값만으로 부족한가</h2>
 *
 * <p>앱은 {@code SALINITY_BAND}(SG 1.021 / 1.024 / 1.026 / 1.028)를 갖고 있고 그건 5단계다.
 * 그런데 우리 값은 수위 접점이 두 개뿐이라 <b>세 구간짜리 계단</b>이다. {@code stage} 를 주지
 * 않으면 앱이 세 구간짜리 추정치를 5단계 밴드에 밀어넣게 되고, 그 순간 <b>앱과 서버가 서로
 * 다른 임계값을 갖는다.</b> 임계값 정본은 백엔드다.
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
 * <p>🔴 <b>{@code sg} 로 판정하지 마라.</b> 구간이 ppt 라 SG 값을 재면 {@code classify} 가
 * 예외도 로그도 없이 영원히 {@code CRITICAL} 을 돌려준다. 여기서 두 값을 같이 들고 다니는
 * 것은 <b>변환 지점을 하나로 못박기 위해서</b>다 — 호출자가 각자 변환하면 그중 하나는 반드시
 * 축을 헷갈린다. 근거는 {@link SalinityUnits} 에 있다.
 *
 * <h2>이 값은 언제나 추정치다</h2>
 *
 * <p>타입 이름이 그 사실을 들고 있어 별도 플래그를 두지 않는다. MQTT payload 의
 * {@code estimated: true} 와 {@code sensor_reading.status='ESTIMATED'} 는 <b>이 타입에서
 * 나온 값이면 참</b>이라, 필드로 만들면 거짓이 될 수 있는 자리만 하나 늘어난다.
 *
 * @param ppt        추정 염도(ppt). 저장·판정에 쓰는 값
 * @param sg         같은 값을 비중으로 환산한 것. <b>표시 전용</b>
 * @param stage      화면 표시 등급. 판정할 구간이 없으면({@code band == null}) {@code null} 이다 —
 *                   모르는 것을 {@code NORMAL} 로 지어내지 않는다
 * @param levelState 이 값을 만든 수위 상태. 오차의 방향이 여기 달려 있다
 *                   ({@link WaterLevelGeometry#representativeHeightCm})
 */
public record SalinityEstimate(BigDecimal ppt,
                               BigDecimal sg,
                               Stage stage,
                               TankLevelState levelState) {

    /**
     * ppt 값에 표시 단위와 판정을 붙인다.
     *
     * <p>판정을 {@code ThresholdBand.classify} + {@code Stage.of} 로 하는 것이 핵심이다.
     * 알림 파이프라인({@code SensorJudge})이 쓰는 것과 <b>같은 코드</b>라, 화면에 뜨는 등급과
     * 푸시가 나가는 등급이 갈라질 수 없다. 여기서 임계값을 다시 계산하면 그 보장이 사라진다.
     *
     * @param band 어항의 염도 구간. 어종이 0행이거나 도감에 염도 범위가 없으면 {@code null}
     */
    public static SalinityEstimate of(BigDecimal ppt, TankLevelState levelState, ThresholdBand band) {
        return new SalinityEstimate(
                ppt,
                SalinityUnits.toSg(ppt),
                band == null ? null : Stage.of(band.classify(ppt)),
                levelState);
    }
}
