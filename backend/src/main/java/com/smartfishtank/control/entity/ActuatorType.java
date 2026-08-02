package com.smartfishtank.control.entity;

/**
 * {@code actuator.type} — DB ENUM 과 값이 일치해야 한다.
 *
 * <p>정본은 {@code V1__init.sql:79} + {@code V20260802_231}({@code WATER_PUMP} 추가)이다.
 *
 * <p><b>순서는 데이터에 영향을 주지 않는다.</b> 엔티티가 {@code @Enumerated(EnumType.STRING)} 이라
 * 이름으로 저장·조회하기 때문이다. 다만 조회 API 응답 순서가 이 선언 순서를 그대로 쓰므로
 * ({@code ActuatorQueryService.DISPLAY_ORDER}) 순서를 바꾸면 <b>화면의 장치 칸 순서가 바뀐다.</b>
 */
public enum ActuatorType {

    HEATER,

    COOLING_FAN,

    AIR_PUMP,

    /**
     * 물펌프. <b>S15P11E205-231 에서 추가했다.</b>
     *
     * <p>왜 필요한가 — 하드웨어가 이 장치의 상태를 실제로 발행한다.
     * <pre>
     * smartFishTank_HW/topics.py:10        DEVICE_WATER_PUMP = ROOT + "/device/water-pump"
     * smartFishTank_HW/device_controller.py:23  DEVICES = ("cooler", "air", "waterPump")
     * smartFishTank_HW/auto_control_runtime.py:126-144  payload {"state":"ON"|"OFF"}, retain=true
     * </pre>
     *
     * <p>이 값이 없으면 <b>조회가 예외로 죽는다.</b> {@code V20260802_231} 이 DB ENUM 에
     * {@code WATER_PUMP} 를 넣고 그 값으로 한 행을 시드하므로, enum 에 값이 없으면 Hibernate 가
     * {@code @Enumerated(STRING)} 을 역매핑하다 {@code IllegalArgumentException: No enum constant}
     * 를 던진다. 기능이 덜 동작하는 정도가 아니라 {@code GET /tanks/{id}/actuators} 전체가 500 이 된다.
     *
     * <p>ERD 정합 문서가 {@code REFILL_PUMP} 를 뺀 적이 있으나("보충펌프 BE 미추적=엣지 자율제어")
     * 그 결정에는 "[열린 충돌] FE-002/FE-010 과 정합 필요" 딱지가 붙어 있었다. 이제 HW 가 상태를
     * 발행한다는 증거가 있고, {@code MqttTopics.commandWaterDevice()}
     * ({@code commands/device/water}) 도 이미 계약에 있다 — 제어 토픽은 있는데 그 장치를 가리킬
     * 값만 없던 모순이 이것으로 해소된다.
     */
    WATER_PUMP,

    FEEDER
}
