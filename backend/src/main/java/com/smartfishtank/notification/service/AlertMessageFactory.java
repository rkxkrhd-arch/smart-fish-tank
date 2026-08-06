package com.smartfishtank.notification.service;

import com.smartfishtank.notification.dto.AlertMessage;
import com.smartfishtank.notification.entity.AlertStage;
import com.smartfishtank.notification.entity.Direction;
import com.smartfishtank.notification.entity.SensorType;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * 센서 경보를 <b>사용자가 읽는 한국어 문장</b>으로 바꾼다. 순수 함수만 담는다 —
 * DB·MQTT·Redis·시계를 건드리지 않아 입력이 같으면 출력이 항상 같다.
 *
 * <h2>문구는 값이 아니라 전이(transition)로 결정된다 (S15P11E205-241)</h2>
 *
 * 같은 28.5℃ 라도 <b>어디서 왔는지</b>에 따라 문장이 다르다. 그래서 진입점이 넷이다.
 *
 * <pre>
 *   정상 → 위험    수온 상승 위험       수온이 위험 단계입니다. 28.5℃까지 올랐어요. …
 *   주의 → 위험    수온 위험           수온이 위험 단계입니다. 28.5℃로 주의에서 위험으로 …
 *   위험 → 정상    수온 정상 회복       수온이 정상 단계입니다. 25.2℃로 정상 범위에 …
 *   위험이 30분    수온 위험 30분 지속   수온이 위험 단계입니다. 30분 동안 이어지고 …
 * </pre>
 *
 * 호출자가 어느 전이인지 <b>이미 알고</b> 부르는 구조라, 여기서 직전 상태를 다시 추론하지 않는다.
 *
 * <h2>본문은 언제나 단계 선언으로 시작한다</h2>
 *
 * 첫 문장이 항상 {@code "{주어} {단계} 단계입니다."} 다. 제목에도 단계가 들어가지만,
 * 푸시 배너는 제목이 잘리기 쉽고 알림함 목록에서는 본문 앞부분만 보인다.
 * <b>어느 쪽만 읽어도 심각도를 알 수 있어야 한다.</b>
 *
 * <p>선언 뒤 문장에서는 주어를 다시 쓰지 않는다 — "수온이 위험 단계입니다. 수온이 28.5℃까지…" 는
 * 사람이 쓰는 문장이 아니다.
 *
 * <h2>🔴 값을 문장에 넣는 센서와 넣지 않는 센서가 갈린다</h2>
 *
 * <pre>
 *   수온 · pH        값을 넣는다      "28.5℃까지 올랐어요"
 *   염도 · 암모니아    단계만 쓴다      (숫자 없이 단계 선언으로 끝낸다)
 * </pre>
 *
 * 염도는 표기 단위가 세 갈래(ppt 내부 · SG 온보딩 · psu payload)로 갈려 있어 숫자를 넣으면
 * <b>어느 단위인지 사용자가 알 수 없다.</b> 암모니아는 애초에 연속값이 아니라 0~3 서수다.
 *
 * <h2>정상 범위는 하드코딩하지 않는다</h2>
 *
 * "정상 범위는 24.0~26.0℃입니다" 의 숫자는 <b>호출자가 도감에서 계산해 넘긴다.</b>
 * 어항에 든 어종이 바뀌면 문장도 따라 바뀌어야 하는데, 상수로 박으면 그 순간 거짓말이 된다.
 *
 * <h2>제목을 공개하는 이유</h2>
 *
 * {@code alert} 테이블에 {@code title} 컬럼이 없어(본문만 저장된다) 목록 API 가 제목을
 * <b>다시 만든다.</b> 그 재생성이 여기 있는 함수를 그대로 부르므로 푸시와 목록이 갈라지지 않는다.
 *
 * <p>인자를 {@link AlertStage} 로 잡은 것은 의도된 것이다. 판정 결과인 {@code alert.domain.Stage}
 * 를 받으면 {@code notification → alert} 방향 의존이 생겨 <b>패키지 순환</b>이 된다.
 */
public final class AlertMessageFactory {

    private AlertMessageFactory() {
    }

    // ================================================================ 전이 문구

    /**
     * 정상에서 이상으로 <b>처음 벗어났을 때</b>. 방향과 조치 안내가 여기에만 붙는다.
     *
     * @param stage     새 단계. {@link AlertStage#NORMAL} 을 넘기면 안 된다 — 회복은 {@link #recovered} 다
     * @param direction 넘어간 방향. 등급형(암모니아)은 {@code null}
     * @param value     측정값. 값을 쓰지 않는 센서는 {@code null} 가능
     * @param normalMin 도감 정상 하한. 문장의 "정상 범위" 가 이것이다. {@code null} 이면 절을 뺀다
     * @param normalMax 도감 정상 상한
     */
    public static AlertMessage entered(SensorType sensorType,
                                       AlertStage stage,
                                       Direction direction,
                                       BigDecimal value,
                                       BigDecimal normalMin,
                                       BigDecimal normalMax) {
        Objects.requireNonNull(sensorType, "sensorType");
        Objects.requireNonNull(stage, "stage");

        StringBuilder body = new StringBuilder(declaration(sensorType, stage));

        if (showsValue(sensorType) && value != null) {
            // 28.5℃까지 올랐어요.  ← 주어는 앞 선언에서 이미 썼다
            body.append(' ').append(valueText(sensorType, value))
                    .append("까지 ").append(direction == Direction.BELOW ? "내려갔어요." : "올랐어요.");

            String range = rangeText(sensorType, normalMin, normalMax);
            if (range != null) {
                body.append(" 정상 범위는 ").append(range).append("입니다.");
            }
        }

        String hint = enteredHint(sensorType, direction);
        if (hint != null) {
            body.append(' ').append(hint);
        }

        return new AlertMessage(enteredTitle(sensorType, stage, direction), body.toString());
    }

    /**
     * 이상 안에서 <b>단계만 바뀌었을 때</b>. 주의↔위험, 암모니아라면 주의↔경고↔위험이다.
     *
     * <p>조치 안내를 붙이지 않는다 — 이미 {@link #entered} 에서 한 번 말했다.
     * 예외는 암모니아뿐이고, 악화 속도가 빨라 환수를 재촉할 값어치가 있다.
     */
    public static AlertMessage changed(SensorType sensorType,
                                       AlertStage previous,
                                       AlertStage current,
                                       BigDecimal value) {
        Objects.requireNonNull(sensorType, "sensorType");
        Objects.requireNonNull(previous, "previous");
        Objects.requireNonNull(current, "current");

        StringBuilder body = new StringBuilder(declaration(sensorType, current));

        body.append(' ');
        if (showsValue(sensorType) && value != null) {
            // 28.5℃로 주의에서 위험으로 바뀌었어요.
            body.append(valueText(sensorType, value)).append("로 ");
        }
        body.append(previous.label()).append("에서 ")
                .append(current.label()).append(euroPostposition(current.label()))
                .append(" 바뀌었어요.");

        if (sensorType == SensorType.AMMONIA) {
            body.append(" 환수를 서둘러 주세요.");
        }

        return new AlertMessage(changedTitle(sensorType, current), body.toString());
    }

    /** 이상에서 정상으로 돌아왔을 때. 방향도 조치도 없다 — 할 일이 끝났다는 뜻이다. */
    public static AlertMessage recovered(SensorType sensorType, BigDecimal value) {
        Objects.requireNonNull(sensorType, "sensorType");

        StringBuilder body = new StringBuilder(declaration(sensorType, AlertStage.NORMAL));

        if (showsValue(sensorType) && value != null) {
            body.append(' ').append(valueText(sensorType, value)).append("로 정상 범위에 들어왔어요.");
        }

        return new AlertMessage(recoveredTitle(sensorType), body.toString());
    }

    /**
     * 등급이 바뀌지 않은 채 {@code minutes} 분이 지났을 때.
     *
     * <p>전이가 아니라 <b>시간</b>이 트리거다. 사용자가 알림을 보고도 아무 조치를 안 한 상황이라,
     * 문장이 조치 안내가 아니라 "직접 확인이 필요해요" 로 끝난다.
     */
    public static AlertMessage sustained(SensorType sensorType,
                                         AlertStage stage,
                                         BigDecimal value,
                                         long minutes) {
        Objects.requireNonNull(sensorType, "sensorType");
        Objects.requireNonNull(stage, "stage");

        StringBuilder body = new StringBuilder(declaration(sensorType, stage))
                .append(' ').append(minutes).append("분 동안 이어지고 있어요.");

        if (showsValue(sensorType) && value != null) {
            body.append(" 현재 ").append(valueText(sensorType, value)).append("입니다.");
        }

        body.append(" 직접 확인이 필요해요.");

        return new AlertMessage(sustainedTitle(sensorType, stage, minutes), body.toString());
    }

    // ================================================================ 사건 문구

    /**
     * 저수위 자동 보충이 <b>시작됐을 때</b>.
     *
     * <p>센서 문구와 형태가 다르다 — 단계도 값도 없다. 수위는 접점 두 개의 조합이라 연속값이 아니고,
     * 사용자가 알아야 할 것은 "지금 기계가 물을 넣고 있다" 하나뿐이다.
     */
    public static AlertMessage refillStarted() {
        return new AlertMessage("저수위 감지",
                "수위가 기준선 아래로 내려가 자동 보충을 시작했어요.");
    }

    /** 저수위 자동 보충이 끝났을 때. */
    public static AlertMessage refillFinished() {
        return new AlertMessage("보충 완료",
                "수위가 정상 범위로 돌아왔어요. 자동 보충을 종료합니다.");
    }

    /**
     * 급여가 끝났을 때.
     *
     * @param timeText 사용자에게 보여줄 시각. 예: {@code "09:00"}
     */
    public static AlertMessage fed(String timeText) {
        return new AlertMessage("급여 완료", timeText + " 급여가 완료됐어요.");
    }

    /**
     * 이상 행동이 감지됐을 때. 요약은 LLM 이 만든다(S15P11E205-240).
     *
     * @param species 어종 이름. 예: {@code "흰동가리"}
     * @param summary 한 문장 요약. 비어 있으면 그 절을 뺀다
     */
    public static AlertMessage behavior(String species, String summary) {
        StringBuilder body = new StringBuilder()
                .append(species).append("의 움직임이 평소와 달라요.");
        if (summary != null && !summary.isBlank()) {
            body.append(' ').append(summary.trim());
        }
        body.append(" 눌러서 자세히 확인해 보세요.");
        return new AlertMessage("이상 행동 감지", body.toString());
    }

    /**
     * AI 이상 행동의 <b>전이</b> 문구({@code S15P11E205-259}). LLM 을 쓰지 않는다.
     *
     * <h4>{@link #behavior}(LLM 판)과 나뉜 이유</h4>
     *
     * 그쪽은 어종 이름과 LLM 한 문장이 있어야 문장이 완성되는데, 이 경로는 <b>5초 주기 MQTT
     * 콜백</b>이다. 거기서 LLM 을 부르면 지연이 콜백을 물고 늘어져 그 사이 telemetry 수신이
     * 밀린다. 해설은 상세 화면({@code ai-report})이 열릴 때 만드는 것이 맞다.
     *
     * <h4>🔴 제목을 인자로 받는다 — 여기서 만들지 않는다</h4>
     *
     * {@code alert} 에 제목 컬럼이 없어 목록 API 가 저장된 {@code stage}·{@code direction} 으로
     * 제목을 <b>다시 만든다</b>({@code AlertTitleResolver.behaviorTitle}). 여기서 따로 만들면
     * 규칙이 두 벌이 되고, 한쪽만 고쳐지는 날 <b>배너와 알림함이 다른 제목</b>을 말한다.
     * 그래서 호출자가 목록과 같은 함수로 뽑은 제목을 그대로 넘긴다.
     *
     * <p>본문이 방향마다 다른 이유 — 저활동은 즉시 육안 확인, 과활동은 수질·합사 점검으로
     * <b>사용자가 할 일이 정반대</b>다. 방향을 지우면 알림을 받고도 무엇을 할지 모른다.
     *
     * @param title     {@code AlertTitleResolver.resolve} 가 만든 제목
     * @param direction {@code null} 이면 해소다. {@code BELOW} 저활동 · {@code ABOVE} 과활동
     */
    public static AlertMessage behaviorTransition(String title, Direction direction) {
        if (direction == null) {
            return new AlertMessage(title, "물고기 움직임이 평소 수준으로 돌아왔어요.");
        }
        if (direction == Direction.BELOW) {
            return new AlertMessage(title,
                    "물고기가 평소보다 덜 움직이고 있어요. 사료 반응과 체색을 눈으로 확인해 주세요.");
        }
        return new AlertMessage(title,
                "물고기가 평소보다 과하게 움직이고 있어요. 수온·수질과 합사 상태를 확인해 주세요.");
    }

    /** 센서가 값을 주지 못할 때. 판정이 아니라 기기 문제라 단계가 없다. */
    public static AlertMessage fault(SensorType sensorType) {
        return new AlertMessage(faultTitle(sensorType),
                "값이 들어오지 않습니다. 기기 연결과 전원을 확인해 주세요.");
    }

    // ================================================================ 제목
    //
    // 목록 API 가 저장된 stage·direction 으로 이 넷 중 하나를 골라 제목을 다시 만든다.
    // 발송 경로도 같은 함수를 부르므로 코드가 한 벌이다.

    /** 예: {@code "수온 상승 주의"} · {@code "암모니아 경고"} */
    public static String enteredTitle(SensorType sensorType, AlertStage stage, Direction direction) {
        // 등급형은 방향이 없다. "암모니아 상승 주의" 는 말이 되지 않는다.
        if (direction == null || !showsDirection(sensorType)) {
            return sensorType.label() + " " + stage.label();
        }
        return sensorType.label()
                + (direction == Direction.BELOW ? " 하락 " : " 상승 ")
                + stage.label();
    }

    /** 예: {@code "수온 위험"}. 단계가 바뀐 것이 사건이라 방향을 다시 말하지 않는다. */
    public static String changedTitle(SensorType sensorType, AlertStage current) {
        return sensorType.label() + " " + current.label();
    }

    /** 예: {@code "수온 정상 회복"} */
    public static String recoveredTitle(SensorType sensorType) {
        return sensorType.label() + " 정상 회복";
    }

    /** 예: {@code "수온 위험 30분 지속"} */
    public static String sustainedTitle(SensorType sensorType, AlertStage stage, long minutes) {
        return sensorType.label() + " " + stage.label() + " " + minutes + "분 지속";
    }

    /** 예: {@code "수온 센서를 확인해 주세요"} */
    public static String faultTitle(SensorType sensorType) {
        return sensorType.label() + " 센서를 확인해 주세요";
    }

    // ================================================================ 내부

    /**
     * 모든 본문의 첫 문장. 예: {@code "수온이 위험 단계입니다."}
     *
     * <p>제목이 잘리거나 목록에서 본문 앞부분만 보여도 심각도가 전달되게 하는 장치다.
     */
    private static String declaration(SensorType sensorType, AlertStage stage) {
        return stageSubject(sensorType) + " " + stage.label() + " 단계입니다.";
    }

    /**
     * 숫자를 문장에 넣는 센서인가.
     *
     * <p>염도는 단위가 세 갈래(ppt·SG·psu)로 갈려 있어 숫자만 보여주면 오해를 부른다.
     * 암모니아는 0~3 서수라 숫자에 의미가 없다. 수위·보충통은 접점이라 값 자체가 상태 코드다.
     */
    private static boolean showsValue(SensorType sensorType) {
        return sensorType == SensorType.TEMPERATURE || sensorType == SensorType.PH;
    }

    /** 방향(상승·하락)이 의미 있는 센서인가. 등급형은 오르내림이 아니라 단계다. */
    private static boolean showsDirection(SensorType sensorType) {
        return sensorType != SensorType.AMMONIA;
    }

    /**
     * 단계를 말할 때의 주어.
     *
     * <p>암모니아만 다르다 — "암모니아가 주의 단계입니다" 보다 "암모니아 수치가 주의 단계입니다" 가
     * 자연스럽다. 물질이 아니라 농도를 가리키기 때문이다.
     */
    private static String stageSubject(SensorType sensorType) {
        return sensorType == SensorType.AMMONIA ? "암모니아 수치가" : sensorType.subject();
    }

    /** 처음 벗어났을 때만 붙는 조치 안내. 권할 근거가 없으면 {@code null} 이라 절이 통째로 빠진다. */
    private static String enteredHint(SensorType sensorType, Direction direction) {
        boolean below = direction == Direction.BELOW;
        return switch (sensorType) {
            // 🔴 방향마다 다르다. 높은데 히터를 확인하라고 하면 상황이 더 나빠진다.
            case TEMPERATURE -> below ? "히터 작동 상태를 확인해 주세요." : "냉각팬 작동 상태를 확인해 주세요.";
            // pH 는 위·아래 모두 환수가 답이라 한 문장으로 둔다.
            case PH -> "환수가 필요한지 확인해 주세요.";
            // 🔴 수위와 염도는 같은 사건에서 함께 나간다(S15P11E205-258). 그래서 문장이
            //    겹치면 사용자가 같은 말을 두 번 읽는다. 역할을 갈랐다 —
            //      수위(원인)  무슨 일이 일어났고 무엇을 하라
            //      염도(결과)  그래서 물이 어떻게 됐다
            //    조치 안내("보충해 주세요")는 원인 쪽만 말한다. 염도가 그것을 또 말하면
            //    두 알림이 사실상 같은 문장이 된다.
            case SALINITY -> below
                    // 도달하지 않는다 — 등급이 수위에서 오고 증발은 한 방향이다.
                    // 기준 염도를 잘못 입력한 어항에서 나올 수 있어 문장은 남긴다.
                    ? "물이 과하게 보충됐을 수 있어요."
                    : "증발로 농도가 높아졌을 수 있어요.";
            case AMMONIA -> "여과 상태와 남은 사료를 확인해 주세요.";
            // 어항 수위는 등급 전이로 알린다(S15P11E205-258). refillStarted/refillFinished 는
            // "기계가 물을 넣기 시작했다" 는 별개의 사건이라 그쪽 문구를 여기서 쓰지 않는다.
            case WATER_LEVEL -> "물이 줄었어요. 담수를 보충해 주세요.";
            // 보충통은 여전히 센서 문구를 쓰지 않는다 — 어항이 아니라 통이다.
            case FRESHWATER_LEVEL -> null;
        };
    }

    /**
     * 앞말의 받침에 따라 {@code "으로"} 와 {@code "로"} 를 고른다.
     *
     * <pre>
     *   위험 → 위험으로     받침(ㅁ)이 있다
     *   경고 → 경고로       받침이 없다
     *   주의 → 주의로       받침이 없다
     * </pre>
     *
     * <p>고정 문자열로 두면 <b>"경고으로 바뀌었어요"</b> 가 나간다. 단계 이름이 넷뿐이라
     * 표로 적어도 되지만, 단계가 늘 때 조용히 틀리는 쪽보다 규칙으로 두는 편이 안전하다.
     *
     * <p>한글 음절은 유니코드에서 {@code 0xAC00} 부터 초성·중성·종성 순으로 배열돼 있고,
     * 종성이 28가지라 {@code (코드 - 0xAC00) % 28 == 0} 이면 받침이 없다.
     * 한글이 아닌 글자(pH 처럼)로 끝나면 받침 없는 것으로 다룬다 — 단계 이름은 늘 한글이라
     * 실제로 걸리지 않지만, 여기서 예외를 던지면 문구 하나 때문에 알림이 사라진다.
     */
    private static String euroPostposition(String word) {
        if (word == null || word.isEmpty()) {
            return "로";
        }
        char last = word.charAt(word.length() - 1);
        if (last < 0xAC00 || last > 0xD7A3) {
            return "로";
        }
        return (last - 0xAC00) % 28 == 0 ? "로" : "으로";
    }

    /** 예: {@code "28.5℃"} · {@code "8.1"}(pH 는 단위 기호가 없다) */
    private static String valueText(SensorType sensorType, BigDecimal value) {
        return num(value, sensorType.scale()) + sensorType.unitSymbol();
    }

    /** 예: {@code "24.0~26.0℃"}. 한쪽이라도 없으면 {@code null} 이라 "정상 범위는" 절이 빠진다. */
    private static String rangeText(SensorType sensorType, BigDecimal min, BigDecimal max) {
        if (min == null || max == null) {
            return null;
        }
        int scale = sensorType.scale();
        return num(min, scale) + "~" + num(max, scale) + sensorType.unitSymbol();
    }

    /**
     * 센서별 소수점으로 고정한다.
     *
     * <p>{@code sensor_reading.value} 는 {@code DECIMAL(10,4)} 라 그대로 쓰면 "28.5000℃" 가 된다.
     * {@code stripTrailingZeros()} 로 지우면 이번엔 정상 범위가 "24~26" 으로 나와 실측값 "28.5" 와
     * 자리수가 어긋난다. 센서마다 의미 있는 정밀도로 <b>고정</b>하는 쪽이 읽기 좋다.
     */
    private static String num(BigDecimal value, int scale) {
        return value.setScale(scale, RoundingMode.HALF_UP).toPlainString();
    }
}
