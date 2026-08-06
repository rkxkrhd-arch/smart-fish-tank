package com.smartfishtank.alert.domain;

import com.smartfishtank.notification.entity.SensorType;
import com.smartfishtank.notification.entity.Severity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * {@code alert} 행 하나 = <b>등급이 바뀐 사건 하나</b>.
 *
 * <p>이상이 이어지는 동안 열려 있는 상태 행이 아니다. 전이가 일어날 때마다 새 행이 쌓이고,
 * 회복도 사건이라 자기 행을 갖는다({@code severity=INFO}).
 * 그래서 {@link AlertStatus#RESOLVED} 는 쓰이지 않고 {@code status} 는 "읽음" 축이다.
 *
 * <h2>🔴 {@code sensorType} 은 {@code notification.entity} 쪽이다</h2>
 *
 * 같은 이름의 enum 이 {@code sensor.entity} 에도 있는데 값이 5개다({@code SALINITY} 없음).
 * DB 의 {@code alert.sensor_type} 은 <b>6값</b>이라 여기는 반드시 {@code notification} 쪽이어야 한다.
 * import 를 잘못 써도 컴파일은 통과하고 의미만 조용히 틀린다 —
 * 다섯 값이 양쪽에 똑같이 있기 때문이다. 변환은 {@code SensorTypeBridge} 한 곳에서만 한다.
 *
 * <h2>스키마 소유</h2>
 *
 * {@code V1__init.sql} + {@code V20260730_1}(BEHAVIOR 제거) + {@code V20260801_1}
 * ({@code measured_value} · {@code measured_at} 추가). 엔티티로 테이블을 만들지 않는다
 * ({@code ddl-auto: validate}).
 */
@Entity
@Table(name = "alert")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Alert {

    /**
     * {@code message} 컬럼이 {@code VARCHAR(255)} 다. 넘치면 INSERT 가
     * {@code Data too long for column} 으로 터지고, 그 예외는 판정 흐름 전체를 멈춘다.
     * 문구가 길어질 수 있으므로 저장 직전에 자른다.
     */
    private static final int MESSAGE_MAX = 255;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "alert_id")
    private Long alertId;

    @Column(name = "tank_id", nullable = false)
    private Long tankId;

    @Column(name = "alert_type", nullable = false)
    @Enumerated(EnumType.STRING)
    private AlertType alertType;

    /** 센서와 무관한 경보(기기 연결 등)가 있어 NULL 허용이다. */
    @Column(name = "sensor_type")
    @Enumerated(EnumType.STRING)
    private SensorType sensorType;

    @Column(name = "severity", nullable = false)
    @Enumerated(EnumType.STRING)
    private Severity severity;

    /**
     * 화면 표시 등급. {@code severity} 와 <b>다른 축</b>이다 — 3단계로는 암모니아
     * {@code ALARM} 과 {@code TOXIC} 을 구분해 되살릴 수 없어 4단계를 따로 둔다.
     */
    @Column(name = "stage", nullable = false)
    @Enumerated(EnumType.STRING)
    private Stage stage;

    /** FE 계약값 {@code UP}/{@code DOWN}. 방향이 의미 없는 알림은 {@code null}. */
    @Column(name = "direction")
    @Enumerated(EnumType.STRING)
    private AlertDirection direction;

    @Column(name = "status", nullable = false)
    @Enumerated(EnumType.STRING)
    private AlertStatus status;

    @Column(name = "message", nullable = false, length = MESSAGE_MAX)
    private String message;

    /** 판정을 내린 서버 시각(UTC). */
    @Column(name = "triggered_at", nullable = false)
    private LocalDateTime triggeredAt;

    /**
     * 마지막 발송 시각. 사건 모델에서는 행이 곧 발송 1건이라 {@code triggeredAt} 과 같다.
     * NOT NULL 이라 채워야 하고, {@code -189} 목록 API 가 정렬 축으로 쓸 수 있다.
     */
    @Column(name = "last_alert_at", nullable = false)
    private LocalDateTime lastAlertAt;

    @Column(name = "acknowledged_by")
    private Long acknowledgedBy;

    @Column(name = "acknowledged_at")
    private LocalDateTime acknowledgedAt;

    @Column(name = "resolved_at")
    private LocalDateTime resolvedAt;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    /**
     * 판정 시점의 센서값.
     *
     * <p>이게 없으면 사용자가 알림을 눌러 앱을 열었을 때 <b>그때 그 값을 되찾을 방법이 없다</b> —
     * FE 는 MQTT 값을 저장하지 않고, 재연결하면 이미 회복된 현재값만 온다.
     *
     * <p>암모니아·기기 알림은 {@code null} 이다. 암모니아의 {@code sensor_reading.value} 는
     * 서수(0~3)라 여기 넣으면 "평균 2.0" 같은 물리적으로 무의미한 집계가 만들어진다.
     */
    @Column(name = "measured_value")
    private BigDecimal measuredValue;

    /** ⚠️ 시간 조건 조회에 쓰지 마라. Pico 시계가 +9시간 미래라 {@code triggeredAt} 보다 크다. */
    @Column(name = "measured_at")
    private LocalDateTime measuredAt;

    private Alert(Long tankId, AlertType alertType, SensorType sensorType, Severity severity,
                  Stage stage, AlertDirection direction, String message, LocalDateTime triggeredAt,
                  BigDecimal measuredValue, LocalDateTime measuredAt) {
        this.tankId = tankId;
        this.alertType = alertType;
        this.sensorType = sensorType;
        this.severity = severity;
        this.stage = stage;
        this.direction = direction;
        this.status = AlertStatus.OPEN;
        this.message = truncate(message);
        this.triggeredAt = triggeredAt;
        this.lastAlertAt = triggeredAt;
        this.createdAt = triggeredAt;
        this.measuredValue = measuredValue;
        this.measuredAt = measuredAt;
    }

    /**
     * 수질 사건 하나를 만든다. 이상이든 회복이든 같은 생성자를 쓴다 —
     * 둘 다 "등급이 바뀌었다" 는 같은 종류의 사건이고 {@code severity}·{@code stage} 만 다르다.
     */
    public static Alert waterQuality(Long tankId, SensorType sensorType, Severity severity,
                                     Stage stage, AlertDirection direction,
                                     String message, LocalDateTime triggeredAt,
                                     BigDecimal measuredValue, LocalDateTime measuredAt) {
        return new Alert(tankId, AlertType.WATER_QUALITY, sensorType, severity, stage, direction,
                message, triggeredAt, measuredValue, measuredAt);
    }

    /**
     * 기기 연결 사건 하나를 만든다({@code S15P11E205-230}). 끊김이든 복구든 같은 생성자를 쓴다 —
     * {@code severity}·{@code stage} 만 다르다({@code WARNING/CAUTION} ↔ {@code INFO/NORMAL}).
     *
     * <p><b>센서·방향·측정값이 모두 {@code null} 이다.</b> 빠뜨린 것이 아니라 이 사건에는 없는 값이다.
     * <ul>
     *   <li>{@code sensorType} — 특정 센서의 문제가 아니라 기기 전체의 문제다.
     *       {@code AlertTypeResolver} 가 {@code alertType=DEVICE} 를 {@code DEVICE_OFFLINE} 으로
     *       매핑하므로 FE 축은 이것만으로 정해진다</li>
     *   <li>{@code direction} — 높낮이가 의미 없다</li>
     *   <li>{@code measuredValue}·{@code measuredAt} — 애초에 측정한 값이 없다.
     *       {@code V20260801_1} 주석이 이 경우를 예상하고 NULL 을 허용해 뒀다</li>
     * </ul>
     *
     * <p>어느 기기가 끊겼는지는 {@code message} 가 말한다("센서 모듈·카메라 모듈이 …").
     * 기기 축을 컬럼으로 만들지 않은 이유는 <b>알림이 어항 단위로 합쳐지기 때문</b>이다 —
     * 억제기 키에 {@code sensorType} 이 {@code null} 이라 Pico 와 Jetson 이 키를 공유하고,
     * 따로 보내면 한쪽이 60분간 삼켜진다. 자세한 근거는 {@code -230} 설계서 §5 에 있다.
     */
    public static Alert device(Long tankId, Severity severity, Stage stage,
                               String message, LocalDateTime triggeredAt) {
        return new Alert(tankId, AlertType.DEVICE, null, severity, stage, null,
                message, triggeredAt, null, null);
    }

    /**
     * 급여 사건 하나를 만든다({@code S15P11E205-271}). 완료든 실패든 같은 생성자를 쓴다 —
     * {@code severity}·{@code stage} 만 다르다({@code INFO/NORMAL} ↔ {@code WARNING/CAUTION}).
     *
     * <h4>🔴 여태 이 행이 만들어지지 않았다</h4>
     *
     * <p>{@code FeederInboundService} 가 {@code AlertNotifier.notifyTankMembers} 로 <b>푸시만</b>
     * 보냈다. 그래서 배너는 뜨는데 <b>알림함은 비어 있었다</b> — 배너를 탭하면 목록으로 가는데
     * 거기 아무것도 없는 상태였다. 목록·배지·필터탭이 전부 이 테이블에서 온다.
     *
     * <p>{@link AlertType#FEEDING} 은 처음부터 열려 있었고 {@code AlertTypeResolver} 도 양방향
     * 매핑을 갖고 있었다. <b>만드는 코드만 없었다.</b>
     *
     * <h4>센서·방향·측정값이 모두 {@code null} 이다</h4>
     *
     * <p>빠뜨린 것이 아니라 이 사건에 없는 값이다. {@link #device} 와 같은 이유다.
     *
     * <ul>
     *   <li>{@code sensorType} — 급여는 센서 사건이 아니다. FE 축은 {@code alertType} 만으로
     *       정해진다({@code AlertTypeResolver} 가 {@code FEEDING} 을 그대로 내보낸다)</li>
     *   <li>{@code direction} — 높낮이가 의미 없다</li>
     *   <li>{@code measuredValue} — 급여량을 넣고 싶어지지만 <b>넣지 마라.</b> 이 칸은 그래프·
     *       집계가 읽는 자리라 거기 그램이 섞이면 "평균 측정값" 에 사료량이 들어간다.
     *       급여량은 {@code message} 가 말한다</li>
     * </ul>
     *
     * <p>⚠️ <b>예약 급여와 수동 급여를 구분하지 않는다.</b> 사용자에게는 둘 다 "사료가 나갔다"
     * 이고 어느 쪽이었는지는 시각이 말한다(예약은 저장해 둔 시각에 온다).
     * 구분이 필요해지면 {@code message} 에 넣는다 — 컬럼을 늘리지 마라.
     */
    public static Alert feeding(Long tankId, Severity severity, Stage stage,
                                String message, LocalDateTime triggeredAt) {
        return new Alert(tankId, AlertType.FEEDING, null, severity, stage, null,
                message, triggeredAt, null, null);
    }

    /**
     * AI 비전이 잡은 이상 행동 사건 하나를 만든다({@code S15P11E205-259}).
     * 이상이든 해소든 같은 생성자를 쓴다 — {@code severity}·{@code stage}·{@code direction} 만 다르다.
     *
     * <h4>🔴 {@code direction} 을 받는 유일한 무센서 팩토리다</h4>
     *
     * {@link #device}·{@link #feeding} 은 방향에 {@code null} 을 넣는다. 여기는 <b>방향이 제목을
     * 가른다</b> — {@code DOWN} 이면 "활동량이 크게 줄었습니다", {@code UP} 이면 "크게 늘었습니다"
     * ({@code AlertTitleResolver.behaviorTitle}). 저활동은 폐사·질병 의심이고 과활동은 스트레스
     * 의심이라 <b>사용자가 할 조치가 정반대</b>다. 방향을 잃으면 알림을 받고도 무엇을 할지 모른다.
     *
     * <p>제목 컬럼이 없어 목록 API 가 저장된 {@code stage}·{@code direction} 으로 제목을 다시
     * 만든다. 그래서 이 두 값이 <b>푸시와 목록을 잇는 유일한 끈</b>이다 — 여기 잘못 넣으면
     * 배너와 알림함이 서로 다른 말을 한다.
     *
     * <h4>센서·측정값은 {@code null} 이다</h4>
     *
     * <ul>
     *   <li>{@code sensorType} — 비전 결과이지 센서 사건이 아니다. FE 축은 {@code alertType} 만으로
     *       정해진다({@code AlertTypeResolver} 가 {@code BEHAVIOR} 를 그대로 내보내고, FE 는 그 값이
     *       정확히 {@code "BEHAVIOR"} 일 때만 상세로 보낸다)</li>
     *   <li>{@code measuredValue} — <b>{@code activity_level} 을 넣지 마라.</b> {@link #feeding} 이
     *       급여량을 거부하는 것과 같은 이유다. 이 칸은 그래프·집계가 "측정값" 으로 읽는 자리인데
     *       활동량은 <b>변환 기준이 미정</b>이라 척도가 아니다(DB 에 쌓인 0~9 는 옛 모델 잔재다).
     *       평균을 내면 물리적으로 무의미한 숫자가 나온다</li>
     *   <li>{@code measuredAt} — 위와 같다. 탐지 시각은 {@code vision_result.detected_at} 에 남는다</li>
     * </ul>
     */
    public static Alert behavior(Long tankId, Severity severity, Stage stage,
                                 AlertDirection direction, String message,
                                 LocalDateTime triggeredAt) {
        return new Alert(tankId, AlertType.BEHAVIOR, null, severity, stage, direction,
                message, triggeredAt, null, null);
    }

    /**
     * {@code VARCHAR(255)} 를 넘지 않게 자른다.
     *
     * <p>말줄임표를 붙이지 않는다 — 그 세 글자 때문에 실제 내용이 더 잘린다.
     * 길이가 문제가 되는 건 예외 상황이고, 그때는 잘린 사실보다 남은 내용이 중요하다.
     */
    private static String truncate(String message) {
        if (message == null) {
            return "";
        }
        return message.length() <= MESSAGE_MAX ? message : message.substring(0, MESSAGE_MAX);
    }
}
