package com.smartfishtank.notification.service;

import com.smartfishtank.notification.dto.AlertMessage;
import com.smartfishtank.notification.entity.AmmoniaGrade;
import com.smartfishtank.notification.entity.Direction;
import com.smartfishtank.notification.entity.SensorType;
import com.smartfishtank.notification.entity.Severity;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * AlertMessageFactory 검증.
 *
 * <p>순수 함수라 <b>mock 이 하나도 없다.</b> DB · MQTT · Redis · 판정 로직에 의존하지 않아
 * 입력이 같으면 출력이 항상 같고, 그래서 문장을 전부 고정할 수 있다.
 * 이상치 판정(Epic -19)이 없는 지금 병렬로 만들 수 있었던 이유가 이것이다.
 */
class AlertMessageFactoryTest {

    private static BigDecimal n(String v) {
        return new BigDecimal(v);
    }

    // ---------- 범위형 센서 ----------

    @Test
    void 수온이_높으면_값과_기준과_행동을_함께_담는다() {
        AlertMessage m = AlertMessageFactory.range(
                SensorType.TEMPERATURE, n("29.3"), n("24.0"), n("27.0"), Direction.ABOVE);

        assertThat(m.title()).isEqualTo("수온이 높습니다");
        // 값만 주면 "29.3℃가 왜 문제야?"를 알 수 없다. 기준이 있어야 판단 근거가 된다.
        assertThat(m.body()).isEqualTo("29.3℃ · 권장 24.0~27.0℃ · 쿨러와 환기를 확인해 주세요");
    }

    @Test
    void 수온이_낮으면_히터를_가리킨다() {
        AlertMessage m = AlertMessageFactory.range(
                SensorType.TEMPERATURE, n("18.4"), n("24.0"), n("27.0"), Direction.BELOW);

        assertThat(m.title()).isEqualTo("수온이 낮습니다");
        // 방향에 따라 사용자가 할 행동이 정반대다. 같은 힌트를 쓰면 알림이 쓸모없어진다.
        assertThat(m.body()).endsWith("히터를 확인해 주세요");
    }

    @Test
    void 단위가_없는_센서는_이름을_앞에_붙인다() {
        AlertMessage m = AlertMessageFactory.range(
                SensorType.PH, n("8.4"), n("6.5"), n("7.5"), Direction.ABOVE);

        assertThat(m.title()).isEqualTo("pH가 높습니다");
        // 단위 기호가 없으면 숫자만 남아 뜻이 사라진다 — "8.4 · 권장 6.5~7.5" 는 읽을 수 없다.
        assertThat(m.body()).isEqualTo("pH 8.4 · 권장 6.5~7.5 · 환수를 고려해 주세요");
    }

    @Test
    void 소수점은_센서별로_고정된다() {
        // DECIMAL(10,4) 를 그대로 쓰면 "29.3000℃" 가 되고,
        // stripTrailingZeros 로 지우면 임계가 "24~27" 로 나와 실측값과 자리수가 어긋난다.
        AlertMessage 수온 = AlertMessageFactory.range(
                SensorType.TEMPERATURE, n("29.3000"), n("24"), n("27"), Direction.ABOVE);
        assertThat(수온.body()).startsWith("29.3℃ · 권장 24.0~27.0℃");

        // 수위는 소수점이 의미 없다.
        AlertMessage 수위 = AlertMessageFactory.range(
                SensorType.WATER_LEVEL, n("42.4"), n("60"), n("100"), Direction.BELOW);
        assertThat(수위.body()).startsWith("42% · 권장 60~100%");
    }

    @Test
    void 반올림은_HALF_UP_이다() {
        AlertMessage m = AlertMessageFactory.range(
                SensorType.TEMPERATURE, n("29.35"), n("24.0"), n("27.0"), Direction.ABOVE);

        assertThat(m.body()).startsWith("29.4℃");
    }

    @Test
    void 임계가_한쪽만_있어도_문장이_된다() {
        AlertMessage 하한만 = AlertMessageFactory.range(
                SensorType.FRESHWATER_LEVEL, n("8"), n("20"), null, Direction.BELOW);
        assertThat(하한만.body()).isEqualTo("8% · 권장 20% 이상 · 보충통을 채워 주세요");

        AlertMessage 상한만 = AlertMessageFactory.range(
                SensorType.WATER_LEVEL, n("104"), null, n("100"), Direction.ABOVE);
        assertThat(상한만.body()).isEqualTo("104% · 권장 100% 이하 · 배수를 확인해 주세요");
    }

    @Test
    void 임계가_아예_없으면_기준_문구를_빼고_보낸다() {
        AlertMessage m = AlertMessageFactory.range(
                SensorType.SALINITY, n("38.2"), null, null, Direction.ABOVE);

        // "권장 null" 같은 문장이 사용자에게 나가면 안 된다.
        assertThat(m.body()).isEqualTo("38.2psu · 담수를 보충해 주세요");
    }

    @Test
    void 보충수가_부족하면_전용_문장을_쓴다() {
        AlertMessage m = AlertMessageFactory.range(
                SensorType.FRESHWATER_LEVEL, n("8"), n("20"), null, Direction.BELOW);

        // "보충수가 낮습니다" 는 어색하다. 보충통은 어항이 아니라 소모품이다.
        assertThat(m.title()).isEqualTo("보충수가 부족합니다");
    }

    @Test
    void 권할_행동이_없으면_힌트를_넣지_않는다() {
        AlertMessage m = AlertMessageFactory.range(
                SensorType.FRESHWATER_LEVEL, n("100"), null, n("95"), Direction.ABOVE);

        // 보충통이 넘치는 상황에 우리가 권할 행동이 없다. 빈 문구를 억지로 만들지 않는다.
        assertThat(m.body()).isEqualTo("100% · 권장 95% 이하");
        assertThat(m.body()).doesNotEndWith("·");
    }

    // ---------- 암모니아 (등급형) ----------

    @Test
    void 암모니아는_등급과_기준농도를_담는다() {
        AlertMessage m = AlertMessageFactory.ammonia(AmmoniaGrade.ALARM, n("0.2"));

        assertThat(m.title()).isEqualTo("암모니아 경고");
        assertThat(m.body()).isEqualTo("약 0.2ppm · 즉시 환수가 필요합니다");
    }

    @Test
    void 기준농도를_모르면_등급만_말한다() {
        // ppm 기준은 시약 제품·로트마다 달라 우리가 상수로 굳히면 거짓이 된다.
        AlertMessage m = AlertMessageFactory.ammonia(AmmoniaGrade.ALERT, null);

        assertThat(m.title()).isEqualTo("암모니아 주의");
        assertThat(m.body()).isEqualTo("주의 단계 · 환수를 준비해 주세요");
    }

    @Test
    void 주의_단계는_준비_이상_단계는_즉시다() {
        assertThat(AlertMessageFactory.ammonia(AmmoniaGrade.ALERT, null).body())
                .endsWith("환수를 준비해 주세요");
        assertThat(AlertMessageFactory.ammonia(AmmoniaGrade.ALARM, null).body())
                .endsWith("즉시 환수가 필요합니다");
        assertThat(AlertMessageFactory.ammonia(AmmoniaGrade.TOXIC, null).body())
                .endsWith("즉시 환수가 필요합니다");
    }

    @Test
    void SAFE_는_회복_문장이_된다() {
        // 암모니아에서 "정상"은 별도 상태가 아니라 등급 하나다.
        AlertMessage m = AlertMessageFactory.ammonia(AmmoniaGrade.SAFE, null);

        assertThat(m.title()).isEqualTo("암모니아가 정상으로 돌아왔습니다");
        assertThat(m.body()).isEqualTo("안전 단계입니다");
    }

    @Test
    void ppm_은_유효숫자를_살린다() {
        // 센서별 고정 자리수를 쓰면 0.02 가 "0.0" 이 되어 의미가 사라진다.
        assertThat(AlertMessageFactory.ammonia(AmmoniaGrade.ALARM, n("0.20")).body())
                .startsWith("약 0.2ppm");
        assertThat(AlertMessageFactory.ammonia(AmmoniaGrade.TOXIC, n("0.02")).body())
                .startsWith("약 0.02ppm");
    }

    @Test
    void ppm_이_정수로_떨어져도_지수표기가_되지_않는다() {
        // stripTrailingZeros() 는 20 을 scale -1 로 만든다. 그대로 두면 "2E+1ppm" 이 나간다.
        assertThat(AlertMessageFactory.ammonia(AmmoniaGrade.TOXIC, n("20")).body())
                .startsWith("약 20ppm");
    }

    @Test
    void 등급이_심각도로_옮겨진다() {
        // 등급 축과 심각도 축을 잇는 유일한 지점이다.
        assertThat(AmmoniaGrade.SAFE.severity()).isEqualTo(Severity.INFO);
        assertThat(AmmoniaGrade.ALERT.severity()).isEqualTo(Severity.WARNING);
        assertThat(AmmoniaGrade.ALARM.severity()).isEqualTo(Severity.CRITICAL);
        assertThat(AmmoniaGrade.TOXIC.severity()).isEqualTo(Severity.CRITICAL);
    }

    @Test
    void 등급의_숫자는_선언순서에_의존하지_않는다() {
        // ordinal() 을 쓰면 중간에 단계를 끼워 넣는 순간 이미 나간 알림들의 숫자 의미가 바뀐다.
        assertThat(AmmoniaGrade.SAFE.level()).isZero();
        assertThat(AmmoniaGrade.TOXIC.level()).isEqualTo(3);
        assertThat(AmmoniaGrade.SAFE.isAbnormal()).isFalse();
        assertThat(AmmoniaGrade.ALERT.isAbnormal()).isTrue();
    }

    // ---------- 회복 · 고장 ----------

    @Test
    void 회복은_현재값만_말하고_조치_주체를_말하지_않는다() {
        AlertMessage m = AlertMessageFactory.recovered(SensorType.TEMPERATURE, n("26.1"));

        assertThat(m.title()).isEqualTo("수온이 정상으로 돌아왔습니다");
        assertThat(m.body()).isEqualTo("현재 26.1℃");
        // "쿨링팬을 가동해 낮췄습니다" 는 확인할 수 없다 — state 토픽이 EC2 ACL 에 없다.
        assertThat(m.body()).doesNotContain("팬").doesNotContain("가동");
    }

    @Test
    void 고장은_어항이_아니라_기기를_가리킨다() {
        AlertMessage m = AlertMessageFactory.fault(SensorType.PH);

        // 범위를 벗어난 것과 값을 믿을 수 없는 것은 사용자가 할 행동이 다르다.
        assertThat(m.title()).isEqualTo("pH 센서를 확인해 주세요");
        assertThat(m.body()).contains("기기 연결");
    }

    // ---------- 센서가 늘어도 깨지지 않는다 ----------

    @ParameterizedTest
    @EnumSource(SensorType.class)
    void 모든_센서가_양방향으로_문장을_만든다(SensorType sensorType) {
        for (Direction direction : Direction.values()) {
            AlertMessage m = AlertMessageFactory.range(
                    sensorType, n("1"), n("2"), n("3"), direction);

            assertThat(m.title()).as("%s %s title", sensorType, direction).isNotBlank();
            assertThat(m.body()).as("%s %s body", sensorType, direction).isNotBlank();
        }
        assertThat(AlertMessageFactory.recovered(sensorType, n("1")).title()).isNotBlank();
        assertThat(AlertMessageFactory.fault(sensorType).title()).isNotBlank();
    }

    @ParameterizedTest
    @EnumSource(SensorType.class)
    void 코드값이_사용자_문장에_새지_않는다(SensorType sensorType) {
        String text = AlertMessageFactory.range(
                sensorType, n("1"), n("2"), n("3"), Direction.ABOVE).title()
                + AlertMessageFactory.range(
                sensorType, n("1"), n("2"), n("3"), Direction.ABOVE).body()
                + AlertMessageFactory.recovered(sensorType, n("1")).body()
                + AlertMessageFactory.fault(sensorType).body();

        // 알림은 개발자가 아니라 사용자가 읽는다. SENSOR_ABNORMAL·ABOVE 같은 값이 보이면 안 된다.
        assertThat(text)
                .doesNotContain(sensorType.name())
                .doesNotContain("ABOVE")
                .doesNotContain("BELOW")
                .doesNotContain("SENSOR_")
                .doesNotContain("null");
    }

    @ParameterizedTest
    @EnumSource(AmmoniaGrade.class)
    void 모든_암모니아_등급이_문장을_만든다(AmmoniaGrade grade) {
        AlertMessage m = AlertMessageFactory.ammonia(grade, n("0.5"));

        assertThat(m.title()).isNotBlank();
        assertThat(m.body()).isNotBlank();
        assertThat(m.title() + m.body()).doesNotContain(grade.name()).doesNotContain("null");
    }

    // ---------- 계약 위반 ----------

    @Test
    void 필수값이_null_이면_바로_터진다() {
        // 판정 쪽 버그를 조용히 "null℃" 로 사용자에게 보내는 것보다 여기서 멈추는 게 낫다.
        // AlertNotifier 가 RuntimeException 을 삼키므로 경보 저장이 되돌려지지도 않는다.
        assertThatNullPointerException().isThrownBy(() -> AlertMessageFactory.range(
                null, n("1"), n("2"), n("3"), Direction.ABOVE));
        assertThatNullPointerException().isThrownBy(() -> AlertMessageFactory.range(
                SensorType.PH, null, n("2"), n("3"), Direction.ABOVE));
        assertThatNullPointerException().isThrownBy(() -> AlertMessageFactory.range(
                SensorType.PH, n("1"), n("2"), n("3"), null));
        assertThatNullPointerException().isThrownBy(() -> AlertMessageFactory.ammonia(null, n("1")));
        assertThatNullPointerException().isThrownBy(() -> AlertMessageFactory.recovered(SensorType.PH, null));
    }
}
