package com.smartfishtank.notification.service;

import com.smartfishtank.notification.dto.AlertMessage;
import com.smartfishtank.notification.entity.AlertStage;
import com.smartfishtank.notification.entity.Direction;
import com.smartfishtank.notification.entity.SensorType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 알림 문구. <b>여기서 고정하는 것은 사용자가 읽는 문장 그 자체다</b>(S15P11E205-241).
 *
 * <p>FE 가 이 문장을 그대로 화면에 뿌린다. 그래서 단언을 {@code contains} 가 아니라
 * <b>완전 일치</b>로 쓴다 — 조사 하나, 마침표 하나가 바뀌어도 잡히게 하려는 것이다.
 * 느슨하게 두면 "대충 비슷한데 어딘가 어색한 문장" 이 조용히 배포된다.
 *
 * <p>순수 함수라 컨테이너도 스프링 컨텍스트도 필요 없다. 몇 밀리초면 끝난다.
 */
class AlertMessageFactoryTest {

    private static final BigDecimal TEMP_MIN = new BigDecimal("24.0");
    private static final BigDecimal TEMP_MAX = new BigDecimal("26.0");
    private static final BigDecimal PH_MIN = new BigDecimal("7.9");
    private static final BigDecimal PH_MAX = new BigDecimal("8.3");

    @Nested
    @DisplayName("정상에서 처음 벗어났을 때")
    class Entered {

        @Test
        @DisplayName("수온이 올라가면 냉각팬을 안내한다")
        void temperatureUp() {
            AlertMessage m = AlertMessageFactory.entered(
                    SensorType.TEMPERATURE, AlertStage.DANGER, Direction.ABOVE,
                    new BigDecimal("28.5"), TEMP_MIN, TEMP_MAX);

            assertThat(m.title()).isEqualTo("수온 상승 위험");
            assertThat(m.body()).isEqualTo(
                    "수온이 위험 단계입니다. 28.5℃까지 올랐어요. 정상 범위는 24.0~26.0℃입니다."
                            + " 냉각팬 작동 상태를 확인해 주세요.");
        }

        @Test
        @DisplayName("수온이 내려가면 히터를 안내한다 — 방향을 뒤집으면 조치가 반대가 된다")
        void temperatureDown() {
            AlertMessage m = AlertMessageFactory.entered(
                    SensorType.TEMPERATURE, AlertStage.CAUTION, Direction.BELOW,
                    new BigDecimal("23.5"), TEMP_MIN, TEMP_MAX);

            assertThat(m.title()).isEqualTo("수온 하락 주의");
            assertThat(m.body()).isEqualTo(
                    "수온이 주의 단계입니다. 23.5℃까지 내려갔어요. 정상 범위는 24.0~26.0℃입니다."
                            + " 히터 작동 상태를 확인해 주세요.");
        }

        @Test
        @DisplayName("pH 는 단위 기호가 없어 숫자만 붙는다. 조치는 위·아래가 같다")
        void ph() {
            AlertMessage up = AlertMessageFactory.entered(
                    SensorType.PH, AlertStage.DANGER, Direction.ABOVE,
                    new BigDecimal("8.9"), PH_MIN, PH_MAX);
            AlertMessage down = AlertMessageFactory.entered(
                    SensorType.PH, AlertStage.DANGER, Direction.BELOW,
                    new BigDecimal("7.2"), PH_MIN, PH_MAX);

            assertThat(up.title()).isEqualTo("pH 상승 위험");
            assertThat(up.body()).isEqualTo(
                    "pH가 위험 단계입니다. 8.9까지 올랐어요. 정상 범위는 7.9~8.3입니다."
                            + " 환수가 필요한지 확인해 주세요.");
            assertThat(down.body()).endsWith("환수가 필요한지 확인해 주세요.");
        }

        @Test
        @DisplayName("염도는 숫자를 쓰지 않는다 — 단위가 세 갈래로 갈려 있어 오해를 부른다")
        void salinityHasNoNumber() {
            AlertMessage m = AlertMessageFactory.entered(
                    SensorType.SALINITY, AlertStage.CAUTION, Direction.ABOVE,
                    new BigDecimal("34.0"), new BigDecimal("26.6"), new BigDecimal("33.2"));

            assertThat(m.title()).isEqualTo("염도 상승 주의");
            assertThat(m.body()).isEqualTo(
                    "염도가 주의 단계입니다. 증발로 농도가 높아졌을 수 있어요.");
            assertThat(m.body()).doesNotContain("34.0").doesNotContain("26.6");
        }

        @Test
        @DisplayName("🔴 수위와 염도 문구가 겹치지 않는다 — 한 사건에 둘이 함께 나간다(S15P11E205-258)")
        void waterLevelAndSalinityMessagesDoNotOverlap() {
            // 수위는 원인과 조치를, 염도는 결과만 말한다. 둘 다 "보충해 주세요" 를 말하면
            // 사용자는 같은 문장을 두 번 읽는다.
            AlertMessage 수위 = AlertMessageFactory.entered(
                    SensorType.WATER_LEVEL, AlertStage.CAUTION, Direction.BELOW, null, null, null);
            AlertMessage 염도 = AlertMessageFactory.entered(
                    SensorType.SALINITY, AlertStage.CAUTION, Direction.ABOVE,
                    new BigDecimal("35.3853"), null, null);

            assertThat(수위.title()).isEqualTo("수위 하락 주의");
            assertThat(염도.title()).isEqualTo("염도 상승 주의");

            assertThat(수위.body()).as("원인 쪽이 조치를 말한다").contains("보충해 주세요");
            assertThat(염도.body()).as("결과만 말한다").doesNotContain("보충해");
            assertThat(수위.body()).isNotEqualTo(염도.body());
        }

        @Test
        @DisplayName("염도가 낮으면 과보충을 의심한다")
        void salinityDown() {
            AlertMessage m = AlertMessageFactory.entered(
                    SensorType.SALINITY, AlertStage.DANGER, Direction.BELOW, null, null, null);

            assertThat(m.title()).isEqualTo("염도 하락 위험");
            assertThat(m.body()).isEqualTo(
                    "염도가 위험 단계입니다. 물이 과하게 보충됐을 수 있어요.");
        }

        @Test
        @DisplayName("암모니아는 방향이 없다 — 오르내림이 아니라 단계다")
        void ammoniaHasNoDirection() {
            AlertMessage m = AlertMessageFactory.entered(
                    SensorType.AMMONIA, AlertStage.CAUTION, null, null, null, null);

            assertThat(m.title()).isEqualTo("암모니아 주의");
            assertThat(m.title()).doesNotContain("상승").doesNotContain("하락");
            assertThat(m.body()).isEqualTo(
                    "암모니아 수치가 주의 단계입니다. 여과 상태와 남은 사료를 확인해 주세요.");
        }

        @Test
        @DisplayName("정상 범위를 모르면 그 절만 빠지고 나머지는 그대로다")
        void withoutRange() {
            AlertMessage m = AlertMessageFactory.entered(
                    SensorType.TEMPERATURE, AlertStage.DANGER, Direction.ABOVE,
                    new BigDecimal("28.5"), null, null);

            assertThat(m.body()).isEqualTo(
                    "수온이 위험 단계입니다. 28.5℃까지 올랐어요. 냉각팬 작동 상태를 확인해 주세요.");
            assertThat(m.body()).doesNotContain("정상 범위");
        }
    }

    @Nested
    @DisplayName("이상 안에서 단계만 바뀌었을 때")
    class Changed {

        @Test
        @DisplayName("이전 단계와 현재 단계를 함께 말한다")
        void temperature() {
            AlertMessage m = AlertMessageFactory.changed(
                    SensorType.TEMPERATURE, AlertStage.CAUTION, AlertStage.DANGER,
                    new BigDecimal("28.5"));

            assertThat(m.title()).isEqualTo("수온 위험");
            assertThat(m.body()).isEqualTo(
                    "수온이 위험 단계입니다. 28.5℃로 주의에서 위험으로 바뀌었어요.");
        }

        @Test
        @DisplayName("제목에 방향을 다시 말하지 않는다 — 사건은 단계 변화지 오르내림이 아니다")
        void titleHasNoDirection() {
            AlertMessage m = AlertMessageFactory.changed(
                    SensorType.TEMPERATURE, AlertStage.DANGER, AlertStage.CAUTION,
                    new BigDecimal("26.5"));

            assertThat(m.title()).isEqualTo("수온 주의");
            assertThat(m.title()).doesNotContain("상승").doesNotContain("하락");
        }

        @Test
        @DisplayName("암모니아만 환수를 재촉한다 — 악화 속도가 빠르다")
        void ammoniaUrgesWaterChange() {
            AlertMessage m = AlertMessageFactory.changed(
                    SensorType.AMMONIA, AlertStage.CAUTION, AlertStage.WARNING, null);

            assertThat(m.title()).isEqualTo("암모니아 경고");
            assertThat(m.body()).isEqualTo(
                    "암모니아 수치가 경고 단계입니다. 주의에서 경고로 바뀌었어요. 환수를 서둘러 주세요.");
        }

        @Test
        @DisplayName("수온·pH 는 조치를 다시 말하지 않는다 — 진입에서 이미 한 번 말했다")
        void noRepeatedHint() {
            AlertMessage m = AlertMessageFactory.changed(
                    SensorType.TEMPERATURE, AlertStage.CAUTION, AlertStage.DANGER,
                    new BigDecimal("28.5"));

            assertThat(m.body()).doesNotContain("냉각팬").doesNotContain("히터");
        }
    }

    @Nested
    @DisplayName("정상으로 돌아왔을 때")
    class Recovered {

        @Test
        @DisplayName("방향도 조치도 없다 — 할 일이 끝났다는 뜻이다")
        void temperature() {
            AlertMessage m = AlertMessageFactory.recovered(
                    SensorType.TEMPERATURE, new BigDecimal("25.2"));

            assertThat(m.title()).isEqualTo("수온 정상 회복");
            assertThat(m.body()).isEqualTo("수온이 정상 단계입니다. 25.2℃로 정상 범위에 들어왔어요.");
            assertThat(m.body()).doesNotContain("확인해 주세요");
        }

        @Test
        @DisplayName("암모니아는 값이 없어 선언 한 문장으로 끝난다")
        void ammonia() {
            AlertMessage m = AlertMessageFactory.recovered(SensorType.AMMONIA, null);

            assertThat(m.title()).isEqualTo("암모니아 정상 회복");
            assertThat(m.body()).isEqualTo("암모니아 수치가 정상 단계입니다.");
        }
    }

    @Nested
    @DisplayName("같은 단계가 이어질 때")
    class Sustained {

        @Test
        @DisplayName("몇 분째인지와 현재값을 말하고 직접 확인을 권한다")
        void temperature() {
            AlertMessage m = AlertMessageFactory.sustained(
                    SensorType.TEMPERATURE, AlertStage.DANGER, new BigDecimal("28.5"), 30);

            assertThat(m.title()).isEqualTo("수온 위험 30분 지속");
            assertThat(m.body()).isEqualTo(
                    "수온이 위험 단계입니다. 30분 동안 이어지고 있어요. 현재 28.5℃입니다."
                            + " 직접 확인이 필요해요.");
        }

        @Test
        @DisplayName("값을 쓰지 않는 센서는 현재값 절이 빠진다")
        void ammonia() {
            AlertMessage m = AlertMessageFactory.sustained(
                    SensorType.AMMONIA, AlertStage.DANGER, null, 45);

            assertThat(m.title()).isEqualTo("암모니아 위험 45분 지속");
            assertThat(m.body()).isEqualTo(
                    "암모니아 수치가 위험 단계입니다. 45분 동안 이어지고 있어요. 직접 확인이 필요해요.");
        }
    }

    @Nested
    @DisplayName("센서 판정이 아닌 사건")
    class Events {

        @Test
        @DisplayName("저수위 자동 보충 시작·완료")
        void refill() {
            assertThat(AlertMessageFactory.refillStarted().title()).isEqualTo("저수위 감지");
            assertThat(AlertMessageFactory.refillStarted().body()).isEqualTo(
                    "수위가 기준선 아래로 내려가 자동 보충을 시작했어요.");

            assertThat(AlertMessageFactory.refillFinished().title()).isEqualTo("보충 완료");
            assertThat(AlertMessageFactory.refillFinished().body()).isEqualTo(
                    "수위가 정상 범위로 돌아왔어요. 자동 보충을 종료합니다.");
        }

        @Test
        @DisplayName("급여 완료")
        void fed() {
            AlertMessage m = AlertMessageFactory.fed("09:00");
            assertThat(m.title()).isEqualTo("급여 완료");
            assertThat(m.body()).isEqualTo("09:00 급여가 완료됐어요.");
        }

        @Test
        @DisplayName("이상 행동 — 요약이 없으면 그 절만 빠진다")
        void behavior() {
            AlertMessage with = AlertMessageFactory.behavior("흰동가리", "먹이 반응이 느려요.");
            assertThat(with.title()).isEqualTo("이상 행동 감지");
            assertThat(with.body()).isEqualTo(
                    "흰동가리의 움직임이 평소와 달라요. 먹이 반응이 느려요. 눌러서 자세히 확인해 보세요.");

            AlertMessage without = AlertMessageFactory.behavior("흰동가리", "  ");
            assertThat(without.body()).isEqualTo(
                    "흰동가리의 움직임이 평소와 달라요. 눌러서 자세히 확인해 보세요.");
        }

        @Test
        @DisplayName("센서 고장은 단계가 없다 — 판정이 아니라 기기 문제다")
        void fault() {
            AlertMessage m = AlertMessageFactory.fault(SensorType.TEMPERATURE);
            assertThat(m.title()).isEqualTo("수온 센서를 확인해 주세요");
            assertThat(m.body()).doesNotContain("단계");
        }
    }

    @Nested
    @DisplayName("모든 판정 문구가 지키는 규칙")
    class Invariants {

        /**
         * 본문 첫 문장이 언제나 단계 선언이어야 한다.
         *
         * <p>푸시 배너는 제목이 잘리기 쉽고 알림함 목록에서는 본문 앞부분만 보인다.
         * 어느 쪽만 읽어도 심각도를 알 수 있어야 한다는 것이 이 규칙의 이유다.
         */
        @Test
        @DisplayName("본문은 언제나 단계 선언으로 시작한다")
        void bodyAlwaysStartsWithStage() {
            BigDecimal v = new BigDecimal("28.5");

            assertThat(AlertMessageFactory.entered(SensorType.TEMPERATURE, AlertStage.DANGER,
                    Direction.ABOVE, v, TEMP_MIN, TEMP_MAX).body())
                    .startsWith("수온이 위험 단계입니다.");

            assertThat(AlertMessageFactory.changed(SensorType.TEMPERATURE, AlertStage.CAUTION,
                    AlertStage.DANGER, v).body())
                    .startsWith("수온이 위험 단계입니다.");

            assertThat(AlertMessageFactory.recovered(SensorType.TEMPERATURE,
                    new BigDecimal("25.2")).body())
                    .startsWith("수온이 정상 단계입니다.");

            assertThat(AlertMessageFactory.sustained(SensorType.TEMPERATURE, AlertStage.DANGER,
                    v, 30).body())
                    .startsWith("수온이 위험 단계입니다.");
        }

        @Test
        @DisplayName("제목에 단계 이름이 반드시 들어간다")
        void titleAlwaysCarriesStage() {
            assertThat(AlertMessageFactory.enteredTitle(
                    SensorType.TEMPERATURE, AlertStage.DANGER, Direction.ABOVE)).contains("위험");
            assertThat(AlertMessageFactory.changedTitle(
                    SensorType.AMMONIA, AlertStage.WARNING)).contains("경고");
            assertThat(AlertMessageFactory.sustainedTitle(
                    SensorType.PH, AlertStage.CAUTION, 15)).contains("주의");
            assertThat(AlertMessageFactory.recoveredTitle(SensorType.PH)).contains("정상");
        }

        /**
         * 받침에 따라 "으로" 와 "로" 가 갈린다. 고정 문자열로 두면 "경고으로" 가 나간다.
         * 단계 이름 넷을 모두 지나가는 유일한 자리라 여기서 고정한다.
         */
        @Test
        @DisplayName("단계 이름 뒤 조사가 받침에 맞는다 — 경고로 · 위험으로")
        void postpositionMatchesFinalConsonant() {
            assertThat(AlertMessageFactory.changed(
                    SensorType.AMMONIA, AlertStage.CAUTION, AlertStage.WARNING, null).body())
                    .contains("경고로 바뀌었어요").doesNotContain("경고으로");

            assertThat(AlertMessageFactory.changed(
                    SensorType.AMMONIA, AlertStage.WARNING, AlertStage.DANGER, null).body())
                    .contains("위험으로 바뀌었어요");

            assertThat(AlertMessageFactory.changed(
                    SensorType.AMMONIA, AlertStage.WARNING, AlertStage.CAUTION, null).body())
                    .contains("주의로 바뀌었어요").doesNotContain("주의으로");
        }

        @Test
        @DisplayName("코드값이 문장에 새어 나오지 않는다 — 사용자는 개발자가 아니다")
        void noEnumNamesLeak() {
            AlertMessage m = AlertMessageFactory.entered(
                    SensorType.TEMPERATURE, AlertStage.DANGER, Direction.ABOVE,
                    new BigDecimal("28.5"), TEMP_MIN, TEMP_MAX);

            assertThat(m.title() + m.body())
                    .doesNotContain("DANGER").doesNotContain("CAUTION")
                    .doesNotContain("ABOVE").doesNotContain("TEMPERATURE");
        }

        /**
         * 자리수를 센서별로 고정하는 이유는 실측값과 정상 범위의 자리수를 맞추기 위해서다.
         * {@code stripTrailingZeros()} 를 쓰면 "28.5℃ … 정상 범위는 24~26℃" 처럼 어긋난다.
         */
        @Test
        @DisplayName("측정값과 정상 범위의 소수 자리수가 같다")
        void scalesMatch() {
            AlertMessage m = AlertMessageFactory.entered(
                    SensorType.TEMPERATURE, AlertStage.DANGER, Direction.ABOVE,
                    new BigDecimal("28.5000"), new BigDecimal("24"), new BigDecimal("26"));

            assertThat(m.body()).contains("28.5℃").contains("24.0~26.0℃");
        }
    }
}
