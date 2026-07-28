package com.smartfishtank.mqtt;

/**
 * MQTT 토픽 계약.
 *
 * <p>정본은 EC2 {@code smart-fish-mosquitto} 의 aclfile(HW팀 소유)이며 이 클래스는 그 사본이다.
 * 계약이 바뀌면 여기만 고친다.
 *
 * <p>{@code e205} 는 팀 코드(네임스페이스)다. 어항·장비 식별자가 아니고 DB의 {@code tank_id} 와도
 * 무관하다. 어항이 여러 개가 되어도 이 자리는 바뀌지 않는다.
 */
public final class MqttTopics {

    private static final String BASE = "smartfishtank/e205";

    private MqttTopics() {
    }

    /** 급여기 → BE. 명령 실행 결과 보고(1회성 이벤트). BE는 구독. */
    public static String commandResult() {
        return BASE + "/commands/result";
    }

    /** 급여기 → BE. 급여기 현재 상태(retain=true). BE는 구독. */
    public static String feederStatus() {
        return BASE + "/status/feeder";
    }

    /** BE → 급여기. 급여 명령(retain=false — 재부팅 시 유령 급여 방지). BE는 발행. */
    public static String feederCommand() {
        return BASE + "/commands/feeder";
    }

    /** BE → 급여기. 급여 일정표(retain=true — 재부팅 시 복원). BE는 발행. */
    public static String feederSchedules() {
        return BASE + "/config/feeder/schedules";
    }
}
