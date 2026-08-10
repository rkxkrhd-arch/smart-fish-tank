package com.smartfishtank.alert.service;

import com.smartfishtank.alert.domain.AlertType;
import com.smartfishtank.common.exception.BusinessException;
import com.smartfishtank.common.exception.ErrorCode;
import com.smartfishtank.notification.entity.SensorType;
import java.util.List;

/**
 * 우리 축({@code alert_type} · {@code sensor_type}) → <b>FE 의 {@code type}</b>.
 *
 * <h2>🔴 FE 의 {@code type} 은 우리 {@code alertType} 이 아니다</h2>
 *
 * 가장 틀리기 쉬운 지점이다. 이름이 같아서 그대로 내보내기 쉬운데 축이 다르다.
 *
 * <pre>
 * 우리 alertType   WATER_QUALITY · LEAK · SENSOR · DEVICE · FEEDING       사건의 종류
 * FE 의 type       TEMPERATURE · PH · AMMONIA · WATER_LEVEL · SALINITY
 *                  FEEDING · BEHAVIOR · SENSOR_FAULT · DEVICE_OFFLINE     센서·사건 혼합
 * </pre>
 *
 * FE 는 이 값으로 <b>아이콘 모양 · 상단 필터 탭 · 상세 진입 여부</b> 세 가지를 정한다.
 * 우리 값을 그대로 보내면 수온·pH·암모니아가 전부 {@code WATER_QUALITY} 한 칸에 뭉쳐
 * 필터 탭이 무너진다.
 *
 * <h2>변환</h2>
 *
 * <pre>
 * sensorType 이 있으면        그 이름 그대로
 * FRESHWATER_LEVEL            → WATER_LEVEL 로 접는다   FE 목록에 없는 값이다(사용자 결정)
 * sensorType 이 없으면        alertType 으로 정한다
 *   SENSOR                    → SENSOR_FAULT
 *   DEVICE                    → DEVICE_OFFLINE
 * </pre>
 *
 * <p><b>정보 손실이 없다.</b> {@code SENSOR_ABNORMAL}/{@code SENSOR_RECOVERED} 구분은
 * {@code stage} 가 한다({@code NORMAL} 이면 복귀). {@code sensorType} 키도 응답에 그대로 남긴다 —
 * 중복이지만 FE 가 둘 중 무엇으로 분기하든 맞게 된다.
 *
 * <p>⚠️ 운영에서 실제로 만들어지는 값은 지금 {@code TEMPERATURE} 하나뿐이다.
 * 판정 대상은 수온·pH·암모니아인데 pH·암모니아 센서 데이터가 들어오지 않고,
 * 값이 들어오는 수위는 판정 대상이 아니다(2026-08-01 실측).
 * <b>FE 의 필터 탭 대부분이 비는 것이 정상이다.</b>
 */
public final class AlertTypeResolver {

    private AlertTypeResolver() {
    }

    /** @param sensorType {@code null} 이면 센서와 무관한 알림이다 */
    public static String resolve(AlertType alertType, SensorType sensorType) {
        if (sensorType != null) {
            // 보충통 잔량은 FE 목록에 없는 값이라 어항 수위로 접는다.
            // 화면에서 둘을 구분할 방법이 없어 접는 편이 모르는 값을 보내는 것보다 낫다.
            return sensorType == SensorType.FRESHWATER_LEVEL
                    ? SensorType.WATER_LEVEL.name()
                    : sensorType.name();
        }

        if (alertType == null) {
            return "UNKNOWN";
        }

        // default 를 두지 않는다. alert_type 에 값이 늘면 컴파일이 깨져 여기를 고치도록 강제된다.
        //
        // 🔴 BEHAVIOR 가 이름 그대로 나가는 것이 이 티켓의 핵심이다(S15P11E205-259).
        //    활동량 알림은 sensor_type 이 null 이라 위 분기를 건너뛰고 여기로 온다.
        //    FE 는 type 이 정확히 "BEHAVIOR" 일 때만 상세 화면으로 보낸다
        //    (notification-card.tsx 의 DETAIL_TYPE). 다른 값으로 접으면 LLM 해설과
        //    활동량 그래프를 열 수 있는 경로가 사라진다.
        return switch (alertType) {
            case SENSOR -> "SENSOR_FAULT";
            case DEVICE -> "DEVICE_OFFLINE";
            case WATER_QUALITY, LEAK, FEEDING, BEHAVIOR -> alertType.name();
        };
    }

    // ================================================================ 역방향

    /*
     * 🔴 아래가 위 resolve 의 역함수다. 같은 파일에 있는 것이 핵심이다.
     *
     * 두 방향이 갈라지면 "목록에는 보이는데 삭제는 안 되는" 알림이 생긴다.
     * 예외도 로그도 나지 않는다 — 사용자가 수온 탭에서 전체 삭제를 눌렀는데
     * 항목이 그대로 남아 있는 것으로만 드러난다.
     * 위 switch 를 고치는 사람이 아래를 못 보고 지나갈 수 없도록 붙여 두었다.
     *
     * 한쪽만 고쳤는지는 AlertInboxActionApiTest 의 왕복 테스트가 잡는다 —
     * "목록의 type 이 T 인 행은 type=T 필터에 반드시 걸린다".
     */

    /**
     * {@code ?type=…} 을 {@code alert} 테이블 조건으로 푼 것.
     *
     * <h2>왜 SQL 조각을 여기서 만드는가</h2>
     *
     * 계층으로만 보면 SQL 은 저장소의 몫이다. 그런데 이 매핑을 "조건 설명" 과 "SQL 렌더링" 으로
     * 나누면 <b>고칠 자리가 둘</b>이 되고, 이 티켓이 막으려는 사고가 정확히 그것이다.
     * 절과 파라미터를 <b>한 메서드가 함께</b> 만들면 둘이 어긋날 수가 없다.
     *
     * <p>🔴 절이 {@code a.sensor_type}·{@code a.alert_type} 을 쓴다. 이 필터를 붙이는 쿼리는
     * {@code alert} 의 별칭이 반드시 {@code a} 여야 한다({@code AlertQueryRepository} 넷 모두 그렇다).
     *
     * @param sqlClause {@code " AND …"} 로 시작하거나 <b>빈 문자열</b>(=전체)이다.
     *                  {@code WHERE} 절 끝에 그대로 이어 붙인다
     * @param params    {@code sqlClause} 의 물음표에 <b>순서대로</b> 대응한다
     */
    public record AlertTypeFilter(String sqlClause, List<Object> params) {

        /** {@code type} 을 생략했을 때. "전체" 탭이다. */
        public static final AlertTypeFilter ALL = new AlertTypeFilter("", List.of());
    }

    /**
     * {@code ?type=TEMPERATURE} 같은 쿼리 파라미터를 필터로 해석한다.
     *
     * <p>어휘는 <b>응답 {@code type} 필드와 같은 값</b>이다. FE 가 목록에서 받은 값을 그대로
     * 되돌려 보내는 것이 이 파라미터의 정의라, 어휘가 하나라도 어긋나면 왕복이 깨진다.
     * 원천은 {@code mobile/constants/alert-stage.ts} 의 {@code ALERT_FILTER_TYPES}(탭 7개)이고,
     * 여기서는 그 탭에 없지만 "전체" 에는 나오는 값들도 함께 받는다 —
     * 서버가 내보낸 값을 서버가 못 받으면 그 자체로 모순이다.
     *
     * <h4>🔴 생략은 전체, 모르는 값은 400 이다</h4>
     *
     * 이 비대칭이 핵심이다. 모르는 값을 조용히 "전체" 로 떨어뜨리면
     * <b>오타 하나로 "수온만 지우기" 가 "전부 지우기" 가 된다.</b> 되돌릴 수 없는 동작이다.
     * {@code GraphInterval.from} 이 같은 이유로 {@link BusinessException} 을 던지고
     * 메시지에 가능한 값을 담는다({@code IllegalArgumentException} 은 핸들러가 안 잡아 500 이 된다).
     *
     * @param raw {@code null}·공백이면 {@link AlertTypeFilter#ALL}
     * @throws BusinessException 모르는 값이면 400(C001)
     */
    public static AlertTypeFilter filterOf(String raw) {
        if (raw == null || raw.isBlank()) {
            return AlertTypeFilter.ALL;
        }

        String type = raw.trim().toUpperCase();
        return switch (type) {
            // resolve 가 sensorType.name() 을 그대로 내보내는 값들.
            case "TEMPERATURE", "PH", "AMMONIA", "SALINITY" -> sensor(type);

            // 🔴 1:2 다. resolve 가 FRESHWATER_LEVEL(보충통)을 WATER_LEVEL 로 접기 때문에
            //    역방향은 두 값을 다 잡아야 한다. 한 값만 잡으면 보충수 알림이
            //    수위 탭 목록에는 보이는데(응답 type 이 WATER_LEVEL 이니까)
            //    그 탭의 전체 삭제에서는 빠진다. 화면을 눈으로 봐서는 안 잡히는 종류다.
            case "WATER_LEVEL" -> new AlertTypeFilter(
                    " AND a.sensor_type IN (?, ?)",
                    List.of(SensorType.WATER_LEVEL.name(), SensorType.FRESHWATER_LEVEL.name()));

            // 🔴 sensor_type IS NULL 이 반드시 붙는다. resolve 는 sensorType 이 없을 때만
            //    alertType 을 보기 때문이다. 이게 빠지면 WATER_QUALITY 필터에
            //    수온·pH·암모니아 알림이 전부 딸려 들어온다 — 지금 쌓이는 알림 전부다.
            case "SENSOR_FAULT" -> alertType(AlertType.SENSOR);
            case "DEVICE_OFFLINE" -> alertType(AlertType.DEVICE);
            case "WATER_QUALITY" -> alertType(AlertType.WATER_QUALITY);
            case "LEAK" -> alertType(AlertType.LEAK);
            case "FEEDING" -> alertType(AlertType.FEEDING);

            // 🔴 2026-08-05 이전에는 여기가 " AND 1 = 0"(언제나 빈 결과)이었다.
            //    BEHAVIOR 가 alert_type ENUM 에서 빠져 있어 서버가 영원히 만들 수 없는
            //    값이었기 때문이다(V20260730_1 · S15P11E205-107).
            //    이제 만든다 — 컬럼과 ENUM 을 되살렸다(S15P11E205-259).
            //
            //    정방향 resolve 가 BEHAVIOR 를 이름 그대로 내보내므로 역방향도 실제 필터여야 한다.
            //    한쪽만 고치면 "AI 행동 탭 목록에는 보이는데 그 탭의 전체 삭제에서는 빠지는"
            //    상태가 된다. AlertInboxActionApiTest 의 왕복 테스트가 그걸 잡는다.
            case "BEHAVIOR" -> alertType(AlertType.BEHAVIOR);

            // FRESHWATER_LEVEL 은 일부러 받지 않는다. resolve 가 내보내지 않는 값이라
            // FE 가 되돌려 보낼 일이 없다. 받아주면 응답에 없는 어휘가 요청에만 생겨
            // "왕복" 이라는 계약이 흐려진다. WATER_LEVEL 로 보내면 함께 잡힌다.
            default -> throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE,
                    "지원하지 않는 알림 type: " + raw + " (가능: TEMPERATURE, PH, AMMONIA, SALINITY, "
                            + "WATER_LEVEL, FEEDING, BEHAVIOR, SENSOR_FAULT, DEVICE_OFFLINE, "
                            + "WATER_QUALITY, LEAK · 생략하면 전체)");
        };
    }

    private static AlertTypeFilter sensor(String sensorTypeName) {
        return new AlertTypeFilter(" AND a.sensor_type = ?", List.of(sensorTypeName));
    }

    private static AlertTypeFilter alertType(AlertType alertType) {
        return new AlertTypeFilter(
                " AND a.sensor_type IS NULL AND a.alert_type = ?", List.of(alertType.name()));
    }
}
