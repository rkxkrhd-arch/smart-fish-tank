package com.smartfishtank.control.support;

/**
 * {@code actuator_event.cause_ref} 문자열 규약 — <b>이 클래스가 유일한 정의처</b>다.
 *
 * <p>{@code device_command} 와 {@code actuator_event} 사이에는 <b>FK 가 없다.</b>
 * 둘을 잇는 것은 이 문자열뿐이라, 규약이 흩어지면 "보냈다" 와 "됐다" 를 영영 못 잇는다.
 * {@code AGENT-TEAM.md:193} 이 "규약을 문서로 고정해야 한다" 고 했는데,
 * 문서만으로는 깨지므로 코드로 고정한다.
 *
 * <pre>
 * command:12    수동 급여 — device_command.command_id 12 의 결과
 * schedule:3    예약 급여 — feeding_schedule.schedule_id 3 이 실행된 것
 * null          대응하는 기록이 없는 실행
 * </pre>
 *
 * <p>⚠️ 테스트에서 이 클래스의 상수를 재사용해 기대값을 만들지 말 것.
 * 같은 재료로 같은 답을 만들면 상수가 틀려도 통과한다. <b>완전 리터럴</b>로 고정한다
 * ({@code MqttTopicsTest} 가 토픽에 대해 쓰는 방식과 같다).
 */
public final class CauseRef {

    private static final String COMMAND_PREFIX = "command:";
    private static final String SCHEDULE_PREFIX = "schedule:";

    private CauseRef() {
    }

    public static String ofCommand(long commandId) {
        return COMMAND_PREFIX + commandId;
    }

    public static String ofSchedule(long scheduleId) {
        return SCHEDULE_PREFIX + scheduleId;
    }
}
