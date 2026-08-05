package com.smartfishtank.notification.entity;

/**
 * 경보를 일으킨 센서. 푸시 payload 의 {@code data.sensorType} 이며 <b>FE 와의 계약</b>이다.
 *
 * <p>값은 DB {@code sensor_type} ENUM 과 일치한다 — {@code V1__init.sql} 의 5개에
 * MQTT 브랜치의 {@code V2} 가 {@code FRESHWATER_LEVEL} 을 더해 6개다.
 * ({@code SALINITY} 는 실측이 아니라 파생값이지만 {@code tank_setting} 에
 * {@code target_salinity_min/max} 가 있는 실사용 센서다.)
 *
 * <p><b>이 enum 은 JPA 엔티티 필드가 아니다.</b> 푸시 payload 를 만드는 데만 쓰이므로
 * {@code ddl-auto: validate} 의 검사 대상이 아니고, 따라서 {@code V2} 머지 전에
 * {@code FRESHWATER_LEVEL} 을 넣어도 부팅이 깨지지 않는다. 나중에 이 값을 엔티티
 * 컬럼에 매핑하게 되면 그때는 마이그레이션이 선행이며, 번호는 <b>관제탑에 확인</b>하고 받는다
 * (V1~V4 는 이미 배정됐다).
 *
 * <p>사람이 읽는 문장 조립에 필요한 것(주어·단위기호·표시 소수점)을 각 상수가 들고 있다.
 * {@link com.smartfishtank.notification.service.AlertMessageFactory} 가 이걸 쓴다.
 */
public enum SensorType {

    /** 수온 (℃) */
    TEMPERATURE("수온", "수온이", "℃", 1),

    /** 산성도. 단위가 없는 무차원 값이라 기호가 빈 문자열이다. */
    PH("pH", "pH가", "", 1),

    /** 암모니아 — 값이 아니라 <b>등급</b>이다. {@link AmmoniaGrade} 참고. */
    AMMONIA("암모니아", "암모니아가", "", 0),

    /** 어항 수위 (%) */
    WATER_LEVEL("수위", "수위가", "%", 0),

    /** 염도 (psu) */
    SALINITY("염도", "염도가", "psu", 1),

    /** 보충수 통의 잔량 (%). 어항이 아니라 <b>보충통</b>이라 WATER_LEVEL 과 물리적으로 별개다. */
    FRESHWATER_LEVEL("보충수 잔량", "보충수가", "%", 0);

    private final String label;
    private final String subject;
    private final String unitSymbol;
    private final int scale;

    SensorType(String label, String subject, String unitSymbol, int scale) {
        this.label = label;
        this.subject = subject;
        this.unitSymbol = unitSymbol;
        this.scale = scale;
    }

    /** 한국어 이름. 예: {@code "수온"} */
    public String label() {
        return label;
    }

    /**
     * 조사까지 붙인 문장의 주어. 예: {@code "수온이"} · {@code "pH가"}
     *
     * <p>조사를 코드로 계산하지 않고 상수에 박아둔 이유 — 한국어 주격 조사는 앞 글자의
     * 받침 유무로 갈리는데, {@code "pH"} 처럼 한글이 아닌 이름은 그 규칙으로 판정할 수 없다
     * (읽으면 "피에이치"라 받침이 있지만 문자로는 없다). 규칙을 짜면 그 하나가 틀린다.
     */
    public String subject() {
        return subject;
    }

    /**
     * 사람에게 보여줄 단위 기호. 예: {@code "℃"}
     *
     * <p>HW 가 telemetry 로 보내오는 {@code unit} 문자열을 쓰지 않는 이유 —
     * 그쪽은 {@code "C"} · {@code "c"} · {@code "celsius"} 중 무엇이 올지 우리가 통제할 수
     * 없다. 저장({@code sensor_reading.unit})은 받은 그대로 하고, <b>사람이 보는 곳에는
     * 여기 값만</b> 쓴다. 그래야 표시가 HW 구현에 흔들리지 않는다.
     *
     * <p><b>푸시 payload 의 {@code data.unit} 도 여기 값이다</b>(2026-08-01 FE 알림 요청서).
     * payload 는 기계값이 아니라 <b>표시 계약</b>이다 — FE 가 목록에 그대로 붙인다.
     * 이전에 {@code sensor_reading.unit}({@code "C"})을 그대로 보내기로 했던 결정은 철회됐다.
     * 되돌리지 마라.
     *
     * <p>⚠️ pH·암모니아는 <b>빈 문자열</b>이다. 단위가 없는 값이라서 그렇고, 그게 맞다.
     * {@code null} 이 아니므로 payload 에서 키가 사라지지는 않는다.
     */
    public String unitSymbol() {
        return unitSymbol;
    }

    /** 문장에 표시할 소수점 자리수. 센서마다 의미 있는 정밀도가 달라 상수로 들고 있다. */
    public int scale() {
        return scale;
    }
}
