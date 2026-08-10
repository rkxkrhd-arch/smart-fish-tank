package com.smartfishtank.mqtt;

/**
 * MQTT 토픽 계약 (계약 v2.0).
 *
 * <p>정본은 EC2 {@code smart-fish-mosquitto} 의 aclfile(HW팀 소유)이며 이 클래스는 그 사본이다.
 * 계약이 바뀌면 여기만 고친다.
 *
 * <p>{@code e205} 는 팀 코드(네임스페이스)다. 어항·장비 식별자가 아니고 DB의 {@code tank_id} 와도
 * 무관하다. 어항이 여러 개가 되어도 이 자리는 바뀌지 않는다.
 *
 * <p><b>⚠️ ACL 위반은 감지할 수 없다.</b> 실측(mosquitto 2.1.2) 결과, 브로커는 계약에 없는 토픽도
 * 구독을 허가(SUBACK 0)한 뒤 전달 시점에 조용히 거른다. 발행도 조용히 버려진다.
 * 즉 토픽 문자열이 틀리면 <b>아무 신호 없이 무반응</b>이다.
 * 방어 수단은 {@code MqttTopicsTest} 의 완전 리터럴 고정과 로컬 {@code mqtt-local} 왕복 테스트뿐이다.
 */
public final class MqttTopics {

    private static final String BASE = "smartfishtank/e205";

    private MqttTopics() {
    }

    /** 급여기 → BE. 명령 실행 결과 보고(1회성 이벤트). BE는 구독. */
    public static String commandResult() {
        return BASE + "/commands/result";
    }

    // ⛔ feederStatus() — status/feeder 는 제거했다 (S15P11E205-257).
    //
    //    펌웨어가 더 이상 발행하지 않는다(smartFishTank_HW/topics.py·main.py 참조 0건,
    //    FEEDER_MQTT_CONTRACT.md 6장이 제거를 명시). 그런데 브로커에는 옛 펌웨어가 남긴
    //    retained 메시지가 남아 있어, 구독을 유지하면 앱이 재시작할 때마다 그 낡은 값을
    //    다시 받아 급여기 상태를 UNKNOWN 으로 덮어썼다 — 되돌려 줄 발행자가 없으므로 영구히 남는다.
    //
    //    급여기 상태의 유일한 원천은 이제 commandResult() 다. 다시 추가하지 마라.

    /** BE → 급여기. 급여 명령(retain=false — 재부팅 시 유령 급여 방지). BE는 발행. */
    public static String feederCommand() {
        return BASE + "/commands/feeder";
    }

    /** BE → 급여기. 급여 일정표(retain=true — 재부팅 시 복원). BE는 발행. */
    public static String feederSchedules() {
        return BASE + "/config/feeder/schedules";
    }

    // ───────────────── 계약 v2.0 신규 · Pico → BE (BE 는 구독) ─────────────────

    /**
     * Pico → BE. 센서값(<b>QoS 1, retain=true</b>). BE는 구독.
     *
     * <p><b>실측 (2026-07-30, EC2 실브로커):</b> 발행은 <b>QoS 1 · retain=true</b> 다.
     * {@code retain=false}·QoS 0 으로 변경 요청했으나 <b>둘 다 반영되지 않았다.</b> 재요청 대기 중.
     *
     * <p>⚠️ 측정할 때 <b>구독 QoS 를 1 로 줘야</b> 발행 QoS 를 알 수 있다.
     * {@code mosquitto_sub} 의 {@code %q} 는 <b>그 구독자에게 전달된 QoS</b>, 즉
     * {@code min(발행, 구독)} 이다. {@code -q} 를 생략하면 기본값 0 으로 구독해
     * 발행이 1 이어도 {@code qos=0} 으로 보인다 — 실제로 이 함정에 걸려 한 번 오판했다.
     *
     * <p><b>QoS 1 의 함의 — 중복이 실제로 온다.</b> at least once 라 브로커가 PUBACK 을
     * 제때 못 받으면 같은 메시지를 다시 보낸다. {@code uq_reading} 위반 처리는
     * <b>선택이 아니라 필수</b>다. 그리고 <b>구독도 QoS 1 이어야 한다</b> —
     * 0 으로 구독하면 브로커가 조용히 다운그레이드해 이점이 사라진다(그래서 1 로 두었다).
     *
     * <p><b>retain=true 의 위험</b> — Pico 가 죽어도 마지막 값이 브로커에 남아
     * <b>죽은 값이 최신값처럼</b> 보인다. 게다가 <b>앱이 재시작할 때마다 과거
     * {@code measuredAt} 이 retained 로 다시 들어온다.</b>
     * 걸러낼 수단은 LWT({@link #statusConnection()})인데 후순위로 밀렸고,
     * 남은 {@code measuredAt} 기준 stale 판정마저 <b>Pico 시계가 약 9시간 미래라 무력하다</b>
     * ({@code +09:00} 이중 적용 추정, 미수정) — age 가 음수라 영원히 "신선함" 으로 나온다.
     */
    public static String telemetry() {
        return BASE + "/telemetry";
    }

    /** Pico → BE. 출력·기능·자동제어 상태(retain=true). BE는 구독. */
    public static String state() {
        return BASE + "/state";
    }

    /**
     * Pico → BE. Pico 자체의 생존 여부 ONLINE/OFFLINE(retain=true, LWT). BE는 구독.
     *
     * <p>이름이 비슷했던 {@code status/feeder}(급여기 상태)와 혼동하지 말 것 — 그쪽은
     * S15P11E205-257 에서 제거했다. 이쪽은 기기가 살아 있는지를 알리는 별개의 토픽이다.
     */
    public static String statusConnection() {
        return BASE + "/status/connection";
    }

    /**
     * Pico → BE. 일반 명령·설정 처리 결과(retain=false). BE는 구독.
     *
     * <p>급여 결과는 {@link #commandResult()} 로 오고, 그 외 명령 결과가 이리로 온다.
     */
    public static String ack() {
        return BASE + "/ack";
    }

    // ───────────────── Jetson(AI) → BE (BE 는 구독) ─────────────────
    //
    // 이 둘만 발행자가 Pico 가 아니라 Jetson 이다(ACL 계정도 jetson_e205 로 다르다).
    // BE 는 읽기만 한다 — ACL 에 backend_e205 의 write 권한이 없으므로 발행하면 조용히 버려진다.

    /**
     * Jetson → BE. 비전 분석 결과(<b>5초 주기, retain=false</b>). BE는 구독.
     *
     * <p><b>실측 (2026-07-30, EC2 실브로커):</b>
     * <pre>
     * {"tankId":1,"detectedAt":"2026-07-30T04:51:54.584Z","activityLevel":0,
     *  "abnormalBehavior":false,"model":"yolo26n-clownfish-v2",
     *  "correlationId":"e92a6a5f-320e-4527-acf0-328c8b97961e"}
     * </pre>
     *
     * <p>{@code detectedAt} 은 <b>UTC + {@code Z}</b> 로 정확하다. Pico({@link #telemetry()})와 달리
     * 시계 보정이 필요 없다 — 같은 코드를 복사해 오면서 9시간 보정을 끌고 오지 말 것.
     *
     * <p>{@code abnormalBehavior} 는 발행되지만 <b>백엔드가 저장하지 않는다</b>(2026-07-30 결정,
     * {@code S15P11E205-107}). {@code vision_result} 의 해당 컬럼은 V20260730_1 에서 DROP 했다.
     */
    public static String ai() {
        return BASE + "/ai";
    }

    /**
     * Jetson → BE. 장비 생존 신호(<b>30초 주기, retain=false</b>). BE는 구독.
     *
     * <p><b>실측:</b> {@code {"tankId":1,"deviceType":"JETSON","sentAt":"2026-07-30T04:51:54.309Z"}}
     *
     * <p>{@link #statusConnection()}({@code status/connection})과 혼동하지 말 것 — 저쪽은 Pico 의
     * LWT 기반 ONLINE/OFFLINE 이고 retain=true 다. 이쪽은 Jetson 이 주기적으로 밀어 올리는
     * 생존 신호라 retain 이 없고, 끊기면 <b>메시지가 그냥 안 온다</b>(OFFLINE 통보가 없다).
     * 그래서 판정은 {@code device.last_seen_at} 의 age 로 한다.
     *
     * <p>토픽 이름에 {@code jetson} 이 없다 — 페이로드의 {@code deviceType} 으로 구분한다.
     * 나중에 Pico 가 같은 토픽을 쓰면 {@code deviceType='RPI5'} 로 들어온다.
     */
    public static String heartbeat() {
        return BASE + "/heartbeat";
    }

    // ───────────────── 계약 v2.0 신규 · BE → Pico (BE 는 발행) ─────────────────
    //
    // 장치 수동 제어는 토픽을 셋으로 나눈다. ACL 은 commands/device/# 와일드카드 한 줄로 커버하지만
    // '#' 는 ACL 전용 표현이다 — 발행은 언제나 구체 토픽으로 한다.
    //
    // 호출부(POST /tanks/{tankId}/commands)는 actuator.type 을 런타임에 보고 셋 중 하나를 고른다.
    // 그 매핑은 한 곳에만 두고, FEEDER 처럼 device 토픽이 없는 타입이 들어오면 조용히 넘어가지 말 것.

    /** BE → Pico. 에어펌프 수동 제어(retain=false). BE는 발행. */
    public static String commandAirDevice() {
        return BASE + "/commands/device/air";
    }

    /** BE → Pico. 물펌프 수동 제어(retain=false). BE는 발행. */
    public static String commandWaterDevice() {
        return BASE + "/commands/device/water";
    }

    /** BE → Pico. 쿨러 수동 제어(retain=false). BE는 발행. */
    public static String commandCoolerDevice() {
        return BASE + "/commands/device/cooler";
    }

    /**
     * BE → Pico. 전체 출력 긴급정지·해제(retain=false). BE는 발행.
     *
     * <p>표기는 하이픈이다 — {@code emergency-stop}. 카멜케이스·언더스코어 아님.
     */
    public static String commandEmergencyStop() {
        return BASE + "/commands/emergency-stop";
    }

    /**
     * BE → Pico. 자동제어 ON/OFF 설정(retain=true). BE는 발행.
     *
     * <p><b>이름이 하드웨어 것이다.</b> 우리가 {@code config/runtime} 이라고 부르던 것을
     * {@code control/config} 로 맞췄다(S15P11E205-246). 펌웨어
     * {@code smartFishTank_HW/topics.py} 의 {@code CONTROL_CONFIG} 가 이미 그 이름으로
     * 구현돼 있어 우리가 따라가는 쪽이 맞다.
     *
     * <h4>페이로드는 불리언 넷뿐이다</h4>
     *
     * <pre>
     * {"autoControl": {"temperature": true, "ph": true, "ammonia": true, "waterLevel": true}}
     * </pre>
     *
     * 이 토픽이 "어종별 임계값·주기" 도 싣는다고 적혀 있던 <b>옛 설명은 틀렸다.</b>
     * {@code control_config.py} 는 <b>임계값을 펌웨어 상수로 고정</b>하고 이 넷만 받는다 —
     * 잘못된 메시지가 안전 한계를 못 바꾸게 한 설계다.
     * 2026-08-02 결론(판정 임계값은 백엔드 소유, 제어 동작점은 펌웨어 소유)과도 맞는다.
     *
     * <h4>🔴 retain=true 로 보내야 한다</h4>
     *
     * Pico 가 재부팅하면 브로커에 남은 마지막 값으로 복원한다. {@code retain=false} 로 보내면
     * 재부팅할 때마다 펌웨어 기본값으로 돌아가 사용자가 저장한 값이 조용히 사라진다.
     *
     * <p>⚠️ 그 기본값은 2026-08-05 부터 <b>전부 켜짐</b>이다
     * ({@code control_config.py:47} {@code DEFAULT_AUTO_CONTROL}, 전에는 전부 꺼짐 —
     * "Safe first boot"). S15P11E205-245 가 {@code tank_setting} 컬럼 기본값을 같은 방향으로
     * 맞췄다. 즉 이제 어긋남은 "일부러 끈 축이 다시 켜지는데 화면은 꺼짐" 쪽으로 나타난다.
     *
     * <h4>⚠️ 남은 설계 부채 — 토픽에 어항 식별자가 없다</h4>
     *
     * {@link #BASE} 의 {@code e205} 는 팀 코드라 {@code tank_id} 와 무관하다.
     * 어항이 2대가 되는 순간 <b>마지막 PUT 이 전체 어항의 하드웨어 설정을 덮어쓴다.</b>
     * DB 는 어항별로 정확히 나뉘므로 저장·조회는 옳다. 하드웨어가 늘기 전에 계약을 고쳐야 한다.
     */
    public static String controlConfig() {
        return BASE + "/control/config";
    }

    // =========================================================================
    // ⛔ 넣지 말 것 — 계약 v2.0 에서 사용하지 않기로 한 4종
    //    snapshot · alerts/active · event · config/calibration
    //
    //    ACL 에 없으므로 조용히 실패한다. 그런데 여기 있으면 누군가 쓴다.
    //    "나중에 쓸지도 모르니 미리" 가 가장 위험한 동기다.
    //      - snapshot            → 센서 이력이 DB 에 있으므로 불필요
    //      - alerts/active·event → 경고 판단은 BE 가 어종 기준(marine_species)으로 하고 alert 테이블에 저장
    //      - config/calibration  → 보정은 HW 자체 처리
    //
    //    MqttTopicsTest 가 이 규칙을 강제한다.
    // =========================================================================
}
