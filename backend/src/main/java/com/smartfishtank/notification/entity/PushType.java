package com.smartfishtank.notification.entity;

/**
 * 푸시 payload 의 {@code data.type} — <b>FE 와의 계약이다.</b>
 * (2026-08-01 FE 알림 요청서로 확정)
 *
 * <p>FE 는 이 값 하나로 세 가지를 정한다.
 * <pre>
 * 아이콘 모양 · 상단 필터 탭 · 상세 진입 여부
 * </pre>
 *
 * <h2>🔴 {@link NotificationType} 과 다른 축이다</h2>
 *
 * 예전에는 {@code data.type} 에 {@code NotificationType} 값({@code SENSOR_ABNORMAL} 같은
 * <b>사건명</b>)을 그대로 실었다. FE 가 그 자리에 기대하는 것은 <b>센서명</b>이다.
 *
 * <pre>
 * NotificationType   무슨 일이 일어났는가   이상 · 회복 · 고장 · 급여     ← 백엔드 내부 축
 * PushType           어느 대상에 대한 것인가  수온 · pH · 급여 · 기기      ← FE 화면 축
 * </pre>
 *
 * <p>둘을 섞지 마라. 내부 축을 그대로 내보내면 백엔드가 사건 종류를 하나 늘리는 순간
 * FE 의 {@code switch} 가 깨진다. 그걸 끊으려고 변환 지점을 하나 둔다.
 *
 * <h2>접어도 정보가 사라지지 않는다</h2>
 *
 * <pre>
 * FRESHWATER_LEVEL → WATER_LEVEL    FE 목록에 보충통 수위가 없다(사용자 결정)
 * FEEDING_DONE     → FEEDING        성패는 severity·stage 가 말한다
 * FEEDING_FAILED   → FEEDING
 * SENSOR_ABNORMAL  → 센서명          이상/회복 구분은 stage 가 말한다 —
 * SENSOR_RECOVERED → 센서명          <b>NORMAL 이면 복귀, 나머지면 이상</b>
 * </pre>
 */
public enum PushType {

    /** 수온 */
    TEMPERATURE(true),

    /** 염도 */
    SALINITY(true),

    /** 산성도 */
    PH(true),

    /** 암모니아 */
    AMMONIA(true),

    /**
     * 어항 수위. 보충통 잔량({@code FRESHWATER_LEVEL})도 여기로 접힌다.
     *
     * <p>사용자 설정에서는 {@code lowWaterRefill}(저수위 자동 보충 알림) 한 칸이 이 값을 덮는다.
     * 접기가 여기서 이미 끝나 있어서 <b>센서 두 개가 토글 하나를 공유하는 것이 저절로 된다.</b>
     */
    WATER_LEVEL(true),

    /** 급여. 완료·실패가 모두 여기로 접힌다. */
    FEEDING(true),

    /**
     * 이상 행동. 판정 주체는 AI 파트이고 원천은 {@code vision_result.abnormal_behavior} 다.
     *
     * <p>2026-08-05 부터 실제로 만들어진다({@code S15P11E205-259}). 그 전까지는 트리거 컬럼이
     * 제거된 상태라 <b>자리만 열려 있던 값</b>이었고, 그 덕분에 되살릴 때
     * {@code user_notification_setting.behavior} 컬럼도 {@code NotificationSettingSql} 의
     * {@code WHEN 'BEHAVIOR'} 절도 <b>고칠 것이 없었다.</b> FE 필터 탭("AI 행동")과
     * 상세 진입 조건도 이미 이 값을 기다리고 있었다.
     */
    BEHAVIOR(true),

    /** 센서 고장 · 값 미수신. <b>사용자가 끌 수 없다</b> — {@link #userConfigurable()} 참고. */
    SENSOR_FAULT(false),

    /** 기기 연결 끊김. <b>사용자가 끌 수 없다</b> — {@link #userConfigurable()} 참고. */
    DEVICE_OFFLINE(false);

    private final boolean userConfigurable;

    PushType(boolean userConfigurable) {
        this.userConfigurable = userConfigurable;
    }

    /**
     * 사용자가 이 알림을 끌 수 있는가. {@code false} 면 설정과 무관하게 항상 발송한다.
     *
     * <h2>기기 문제를 끌 수 없게 한 이유 (2026-08-01 확정)</h2>
     *
     * <b>① 의미가 다르다.</b> "수온 알림 끄기" 는 <i>수온이 높다고 알리지 마라</i> 이지
     * <i>온도계가 죽어도 알리지 마라</i> 가 아니다. 값이 범위를 벗어난 것과 값을 믿을 수 없는 것은
     * 사용자가 할 행동이 다르다 — 앞은 어항을 손보는 것이고 뒤는 기기를 손보는 것이다.
     * {@link NotificationType} 이 이 둘을 이미 다른 타입으로 나눠둔 이유와 같다.
     *
     * <p><b>② 실패의 무게가 비대칭이다.</b>
     * <pre>
     * 껐는데 보냄     가벼운 성가심. 억제 창이 60분이라 드물다
     * 켰는데 안 보냄  사용자는 "조용하니 정상" 으로 읽는다. 실제로는 아무것도 측정되지 않는 중이다
     *                → 알림 체계 전체가 조용히 죽는다
     * </pre>
     *
     * <p><b>③ FE 도 같은 결론이다.</b> 요청서에서 {@code DEVICE_OFFLINE} 억제를 30분 이상으로
     * 올려달라고 했을 뿐(우리는 이미 60분) <b>토글 항목 추가는 불필요하다고 명시</b>했다.
     *
     * <p>🔴 <b>"수온 토글이 꺼져 있으면 수온 센서의 {@code SENSOR_FAULT} 도 막자" 는 안은
     * 검토하고 기각했다.</b> 되살리지 마라 — 센서 고장은 그 센서의 <i>값에 대한</i> 알림이 아니라
     * <i>기기에 대한</i> 알림이고, 그렇게 하면 토글의 의미가 사용자가 이해한 것과 달라진다.
     *
     * <p>이 정보를 enum 이 들고 있어서 <b>예외 목록을 코드 어딘가에 따로 두지 않는다.</b>
     * 값이 {@code false} 인 상수가 정확히 그 둘이고, 필터를 건너뛰는 조건이 여기서 읽힌다.
     */
    public boolean userConfigurable() {
        return userConfigurable;
    }

    /**
     * 내부 축 두 개 → FE 축 하나.
     *
     * <p>{@code sensorType} 이 있으면 <b>그쪽이 이긴다.</b> 센서가 붙은 알림은 무슨 일이
     * 일어났든 FE 에서 그 센서의 항목이기 때문이다.
     *
     * @param sensorType 센서와 무관한 알림(급여·기기 연결)은 {@code null}
     * @return 대응하는 FE 계약값. 정할 수 없으면 {@code null} — 아래 설명 참조
     */
    public static PushType of(NotificationType type, SensorType sensorType) {
        if (sensorType != null) {
            return switch (sensorType) {
                case TEMPERATURE -> TEMPERATURE;
                case PH -> PH;
                case AMMONIA -> AMMONIA;
                case SALINITY -> SALINITY;
                // 보충통 잔량은 FE 목록에 없다. 어항 수위로 접는다(사용자 결정).
                case WATER_LEVEL, FRESHWATER_LEVEL -> WATER_LEVEL;
            };
        }

        return switch (type) {
            case FEEDING_DONE, FEEDING_FAILED -> FEEDING;
            // 복구도 같은 값으로 접는다. FE 축은 "어느 대상에 대한 것인가" 이고 대상은 둘 다 기기다.
            // 끊김인지 복구인지는 stage 가 말한다(NORMAL 이면 복귀) — FEEDING_DONE/FAILED 와 같은 구조.
            case DEVICE_OFFLINE, DEVICE_ONLINE -> DEVICE_OFFLINE;
            case SENSOR_FAULT -> SENSOR_FAULT;

            // 이상·해소가 같은 값으로 접힌다. 위 둘과 같은 구조다 —
            // 대상은 "AI 가 본 행동" 하나이고, 이상인지 해소인지는 stage 가 말한다.
            //
            // 🔴 SENSOR_ABNORMAL 과 달리 null 이 아니다. 센서가 없어도 대상이 확정돼 있다 —
            //    활동량은 애초에 센서 축이 아니라 비전 축이라 sensorType 을 물을 필요가 없다.
            //    BEHAVIOR 는 userConfigurable=true 이므로 user_notification_setting.behavior
            //    토글이 그대로 적용된다(NotificationSettingSql 에 이미 WHEN 절이 있다).
            case BEHAVIOR_ABNORMAL, BEHAVIOR_RECOVERED -> BEHAVIOR;

            // 센서 경보인데 어느 센서인지 모른다 = 호출자의 버그다.
            // 여기서 아무 값이나 고르면 FE 가 엉뚱한 화면으로 보낸다 — 그건 조용히 틀리는 쪽이고,
            // 발송 로그만 봐서는 절대 찾을 수 없다. 정하지 못했다는 사실을 그대로 돌려준다.
            case SENSOR_ABNORMAL, SENSOR_RECOVERED -> null;
        };
    }
}
