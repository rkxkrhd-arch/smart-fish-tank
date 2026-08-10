package com.smartfishtank.alert.service;

import com.smartfishtank.alert.domain.AlertDirection;
import com.smartfishtank.alert.domain.AlertType;
import com.smartfishtank.alert.domain.Stage;
import com.smartfishtank.notification.entity.SensorType;
import com.smartfishtank.notification.service.AlertMessageFactory;

/**
 * 저장된 컬럼으로 알림 <b>제목</b>을 되살린다.
 *
 * <h2>왜 되살려야 하나</h2>
 *
 * {@code alert} 테이블에는 제목 컬럼이 없다. 발송 시점에 만든 {@code AlertMessage} 중
 * <b>본문만</b> {@code message} 에 저장되고 제목은 푸시 payload 로만 나간 뒤 사라진다.
 * 그런데 목록 API 는 제목을 준다. 그래서 조회 시점에 다시 만든다.
 *
 * <p>컬럼을 추가해 저장하는 쪽이 단순하지만 {@code alert} 테이블은 {@code S15P11E205-186} 이
 * 방금 {@code ALTER} 했고, 같은 테이블을 두 브랜치가 동시에 고치지 않는다는 규칙이 있다.
 *
 * <h2>🔴 문구 규칙을 여기에 두지 않는다</h2>
 *
 * 문자열을 만드는 것은 전부 {@link AlertMessageFactory} 다. 이 클래스는 <b>어느 것을 부를지</b>
 * 고르기만 한다. 규칙이 두 벌이 되면 한쪽만 고쳐지는 날이 오고, 그러면 같은 사건인데
 * 푸시와 목록의 제목이 달라진다 — 사용자가 가장 먼저 알아채는 종류의 불일치다.
 *
 * <h2>고르는 규칙</h2>
 *
 * <pre>
 * stage = NORMAL              회복이다        → recoveredTitle
 * AMMONIA + stage ≠ NORMAL    등급형이다      → ammoniaTitle(stage 역매핑)
 * alertType = SENSOR          센서 고장이다    → faultTitle
 * 그 밖                        범위 이탈이다    → rangeTitle
 * </pre>
 *
 * <p>{@code stage} 가 {@code NORMAL} 이면 센서를 가리지 않고 회복이다. 암모니아의
 * {@code SAFE} 도 같은 문장이라 갈래를 나눌 필요가 없다.
 */
public final class AlertTitleResolver {

    private AlertTitleResolver() {
    }

    /**
     * @param sensorType {@code null} 이면 센서와 무관한 알림이다(기기 연결 등)
     * @param direction  {@code null} 이면 방향이 없는 알림이다. 그때는 낮은 쪽 문장을 쓴다 —
     *                   아래 {@link #fallbackDirection} 참고
     * @return 사람이 읽는 제목. 어떤 입력에도 {@code null} 을 돌려주지 않는다
     */
    public static String resolve(AlertType alertType,
                                 SensorType sensorType,
                                 Stage stage,
                                 AlertDirection direction) {
        return resolve(alertType, sensorType, stage, direction, null);
    }

    /**
     * 직전 단계까지 아는 버전. <b>제목이 갈리는 지점이 여기다</b>(S15P11E205-241).
     *
     * <pre>
     *   prevStage = NORMAL 또는 null   처음 벗어난 것    "수온 상승 위험"
     *   prevStage = 다른 이상 단계       단계만 바뀐 것    "수온 위험"
     * </pre>
     *
     * <p>🔴 이 인자가 없으면 둘을 구별할 수 없다. 저장된 {@code stage}·{@code direction} 만으로는
     * 주의에서 위험으로 올라간 알림과 정상에서 위험으로 튄 알림이 <b>완전히 같아 보인다.</b>
     * 그래서 {@code alert.prev_stage} 컬럼을 새로 두었다.
     *
     * <p>{@code null} 이면 처음 벗어난 것으로 다룬다 — 컬럼이 생기기 전의 옛 행이 그렇다.
     * 방향까지 담은 쪽이 정보가 많아 덜 잃는다.
     */
    public static String resolve(AlertType alertType,
                                 SensorType sensorType,
                                 Stage stage,
                                 AlertDirection direction,
                                 Stage prevStage) {

        if (sensorType == null) {
            // 센서가 없는 알림. 종류 이름으로 문장을 만든다.
            //
            // 🔴 stage 를 함께 넘긴다. 이 분기가 아래 "stage == NORMAL" 검사보다 먼저라서,
            //    넘기지 않으면 기기 복구 행(stage=NORMAL)이 끊김과 똑같은 제목을 받는다 —
            //    본문은 "다시 연결되었습니다" 인데 제목은 "확인해 주세요" 가 되어 반대말을 한다.
            //    (S15P11E205-230 이 DEVICE 행의 생성 주체가 되면서 실제로 발생하는 조합이다.
            //     recoveredTitle 로 보낼 수는 없다 — 그쪽은 sensorType 을 요구한다.)
            return typeOnlyTitle(alertType, stage, direction);
        }

        if (stage == Stage.NORMAL) {
            return AlertMessageFactory.recoveredTitle(sensorType);
        }

        if (alertType == AlertType.SENSOR) {
            return AlertMessageFactory.faultTitle(sensorType);
        }

        // 이상 안에서 단계만 바뀐 경우. 직전이 정상이 아니었다는 뜻이다.
        if (prevStage != null && prevStage != Stage.NORMAL) {
            return AlertMessageFactory.changedTitle(sensorType, stage.toAlertStage());
        }

        // 처음 벗어난 경우. 등급형(암모니아)은 방향이 없어 팩토리가 알아서 뺀다.
        return AlertMessageFactory.enteredTitle(
                sensorType,
                stage.toAlertStage(),
                sensorType == SensorType.AMMONIA ? null : fallbackDirection(direction));
    }

    /**
     * 방향이 저장돼 있지 않은 이상 알림의 처리.
     *
     * <p>{@code direction} 이 {@code null} 인 이상 알림은 지금 만들어지지 않는다 —
     * 범위 이탈은 항상 방향을 함께 저장한다({@code AlertPipeline}). 그래도 옛 행이나
     * 새 알림 종류가 그런 조합을 만들 수 있어 갈래를 남긴다.
     *
     * <p>{@code BELOW} 로 떨어뜨리는 이유는 그쪽이 <b>덜 위험한 오해</b>라서다.
     * "낮습니다" 를 잘못 보여주면 사용자가 확인하러 가고, "높습니다" 를 잘못 보여주면
     * 반대 조치(냉각)를 하게 된다.
     */
    private static com.smartfishtank.notification.entity.Direction fallbackDirection(
            AlertDirection direction) {
        return direction == null
                ? com.smartfishtank.notification.entity.Direction.BELOW
                : direction.toDirection();
    }

    /**
     * 센서가 없는 알림의 제목. {@code switch} 에 {@code default} 를 두지 않아 값이 늘면 컴파일이 깨진다.
     *
     * <p>{@code DEVICE}·{@code BEHAVIOR} 만 {@code stage} 를 본다. 둘은 <b>이상과 복구가 모두
     * 행으로 남는</b> 무센서 알림이라서다({@code S15P11E205-230} · {@code -259}).
     * 누수·급여는 아직 생성 주체가 없고, 생길 때 복구 개념이 있으면 갈래를 늘리면 된다.
     *
     * <p>{@code BEHAVIOR} 는 {@code direction} 까지 본다 — 아래 설명 참조.
     */
    private static String typeOnlyTitle(AlertType alertType, Stage stage, AlertDirection direction) {
        if (alertType == null) {
            return "알림";
        }
        return switch (alertType) {
            case WATER_QUALITY -> "수질을 확인해 주세요";
            case LEAK -> "누수가 감지되었습니다";
            case SENSOR -> "센서를 확인해 주세요";
            case DEVICE -> stage == Stage.NORMAL
                    ? "기기 연결이 복구되었습니다"
                    : "기기 연결을 확인해 주세요";
            case FEEDING -> "급여 알림";
            case BEHAVIOR -> behaviorTitle(stage, direction);
        };
    }

    /**
     * AI 이상 행동의 제목({@code S15P11E205-259}).
     *
     * <pre>
     * NORMAL   활동이 정상으로 돌아왔습니다
     * DOWN     활동량이 크게 줄었습니다     저활동 — 폐사·질병 의심
     * UP       활동량이 크게 늘었습니다     과활동 — 스트레스 의심
     * </pre>
     *
     * <h4>🔴 방향을 반드시 제목에 담는다</h4>
     *
     * 저활동과 과활동은 사용자가 할 조치가 정반대다 — 앞은 즉시 육안 확인이고 뒤는 수질·합사
     * 점검이다. "이상 행동이 감지되었습니다" 만 보여주면 <b>알림을 받고도 무엇을 할지 모른다.</b>
     * 방향 값을 AI 파트에 따로 요청해서 받아낸 이유가 이것이다(2026-08-05 계약).
     *
     * <p>{@code direction} 이 {@code null} 인 이상 알림은 지금 만들어지지 않는다 —
     * {@code BehaviorAlertPipeline} 이 {@code LOW}/{@code HIGH} 에서 항상 방향을 채운다.
     * 그래도 옛 행이나 계약 변경이 그런 조합을 만들 수 있어 갈래를 남긴다.
     * <b>여기서 방향을 추측하지 않는다</b> — 모르면 모른다고 쓰는 편이, 반대로 안내해
     * 사용자가 엉뚱한 조치를 하는 것보다 낫다.
     */
    private static String behaviorTitle(Stage stage, AlertDirection direction) {
        if (stage == Stage.NORMAL) {
            return "활동이 정상으로 돌아왔습니다";
        }
        if (direction == AlertDirection.DOWN) {
            return "활동량이 크게 줄었습니다";
        }
        if (direction == AlertDirection.UP) {
            return "활동량이 크게 늘었습니다";
        }
        return "이상 행동이 감지되었습니다";
    }
}
