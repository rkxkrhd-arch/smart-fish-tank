package com.smartfishtank.sensor.dto;

/**
 * {@code smartfishtank/e205/telemetry} 페이로드.
 *
 * <pre>
 * {"sequence":96,"measuredAt":"2026-07-29T23:23:27+09:00","temperature":20.62,
 *  "ph":null,
 *  "waterLevel":{"tankNormal":false,"tankAbnormal":true,"freshwaterAvailable":false},
 *  "ammonia":null}
 * </pre>
 *
 * <p><b>모든 필드가 래퍼 타입이다.</b> HW 확답에 따르면 센서가 고장나면 해당 필드가
 * {@code null} 로 온다. {@code double}·{@code long} 을 쓰면 {@code null} 이 {@code 0.0}·{@code 0} 으로
 * 채워져 <b>"수온 0도"</b> 가 정상값처럼 저장된다. 고장을 감지하기는커녕 <b>가짜 정상값</b>을
 * 만들어내므로 원시 타입을 쓰면 안 된다.
 *
 * <p>{@code measuredAt} 은 {@code String} 으로 받는다. ISO-8601 에 {@code +09:00} 오프셋이 붙어 있어
 * {@code LocalDateTime} 으로 직접 바인딩하면 파싱이 깨지거나 9시간이 조용히 틀어진다.
 * 변환은 {@code TelemetryMapper} 가 {@code OffsetDateTime} 으로 파싱해 UTC 로 맞춘다.
 *
 * <p>{@code ammonia} 도 {@code String} 이다. {@code AmmoniaLevel} 로 직접 바인딩하면 계약에 없는 값이
 * 왔을 때 Jackson 이 예외를 던져 <b>메시지 전체가 유실된다.</b> 문자열로 받아 파싱 실패를
 * 그 센서 하나만 건너뛰는 것으로 처리한다.
 *
 * <p>{@code schemaVersion}·{@code uptimeSeconds} 처럼 여기 없는 필드가 와도 죽지 않으려면
 * {@code ObjectMapper} 에 {@code FAIL_ON_UNKNOWN_PROPERTIES=false} 가 켜져 있어야 한다.
 */
public record TelemetryPayload(
        Long sequence,
        String measuredAt,
        Double temperature,
        Double ph,
        WaterLevel waterLevel,
        String ammonia
) {

    /**
     * 수위 센서 3종.
     *
     * <p>{@code tankNormal} 과 {@code tankAbnormal} 은 <b>같은 어항 수위를 두 소자가</b> 보는 것이라
     * 조합에 의미가 있다. {@code tankAbnormal}(GP9) 이 <b>위</b>쪽 과수위 접점이고
     * {@code tankNormal}(GP8) 이 아래다. 그래서 <b>{@code (tankNormal=false, tankAbnormal=true)}
     * 가 물리적으로 불가능한 조합 = 고장</b>이다 — 아래가 노출됐는데 위가 잠길 수는 없다.
     * 판정은 {@code TankLevelState} 한 곳에서만 한다.
     *
     * <p>🔴 2026-08-02 정정(-232). 이전 판에는 "둘 다 참이면 물리적으로 불가능 = 고장" 이라고
     * 적혀 있었으나 <b>틀렸다.</b> 둘 다 잠긴 것은 과수위이고 HW 펌웨어가 그때 배수 펌프를 돌린다.
     *
     * <p>{@code freshwaterAvailable} 은 어항이 아니라 <b>담수 보충통</b>이라 물리적으로 별개다.
     */
    public record WaterLevel(
            Boolean tankNormal,
            Boolean tankAbnormal,
            Boolean freshwaterAvailable
    ) {
    }
}
