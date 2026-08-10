package com.smartfishtank.control.dto;

/**
 * 자동 급여 ON/OFF — {@code smartfishtank/e205/control/config} 로 나가는 JSON.
 * <b>retain=true · QoS 1</b> ({@code FEEDER_MQTT_CONTRACT.md} 2장).
 *
 * <pre>
 * {"feeder":true}    예약 급여 실행 허용
 * {"feeder":false}   예약 급여 실행만 차단 — 저장된 시각·급여량은 그대로 남는다
 * </pre>
 *
 * <p>계약서 101-102행 — {@code feeder:false} 는 <b>예약 실행만</b> 막는다.
 * 수동 급여는 {@code false} 상태에서도 가능하다.
 *
 * <h2>🔴 {@code ControlConfigMessage} 와 같은 토픽이지만 다른 메시지다</h2>
 *
 * <p>{@code tanksetting/ControlConfigMessage} 는 자동제어 네 축
 * ({@code temperature}·{@code ph}·{@code ammonia}·{@code waterLevel})을 보내고,
 * 이 메시지는 급여 한 키만 보낸다. <b>둘을 합치지 마라</b> —
 * {@code ControlConfigMessage} javadoc 이 "이 record 에 필드를 추가하지 마라" 고 못박았고,
 * 급여는 그 record 를 만드는 {@code AutoControlSettings}(DB의 {@code auto_control_*} 세 축)에
 * 속하지 않는다.
 *
 * <h2>🔴 두 메시지가 retained 슬롯 하나를 공유한다 — 알려진 위험</h2>
 *
 * <p>MQTT 는 토픽당 retained 메시지를 <b>하나만</b> 보관한다. 그래서 이 메시지를 발행하면
 * 브로커에 남아 있던 {@code {"autoControl":{...}}} 가 <b>덮어써진다</b>(그 반대도 마찬가지다).
 *
 * <p>치명적이지 않은 이유 — 펌웨어 {@code control_config.py:202} 의 {@code apply()} 가
 * <b>부분 병합</b>이고 {@code save()} 가 결과를 플래시({@code /control_config.json})에 적는다.
 * 기기는 부팅할 때 플래시에서 복원한 뒤 retained 메시지를 위에 얹는다.
 * 즉 <b>기기 플래시가 병합 상태의 정본</b>이다.
 *
 * <p>남는 위험은 <b>기기 플래시가 비어 있을 때</b>(첫 부팅·초기화)다. 그때는 retained 슬롯에
 * 남은 한쪽만 받고 나머지는 "Safe first boot" 기본값(전부 꺼짐)이 된다.
 * 복구는 반대쪽 저장을 한 번 더 하면 된다.
 *
 * <h2>🔴 커밋된 펌웨어는 이 메시지를 거부한다 — HW 갱신 전제</h2>
 *
 * <p>{@code control_config.py:24} 의 {@code CONTROL_KEYS} 에 {@code feeder} 가 없고,
 * {@code :129-133} 이 모르는 키를 만나면 {@code ValueError} 로 <b>메시지 전체를 폐기</b>한다.
 * 계약서를 정본으로 삼기로 했으므로({@code S15P11E205-257} 결정) 계약서 문구대로 발행한다.
 *
 * <p>거부되더라도 기기에 이미 적용된 자동제어 값은 <b>바뀌지 않는다</b> —
 * {@code _settings_from_payload} 가 상태를 건드리기 전에 예외를 던지기 때문이다.
 * 증상은 {@code auto_control_config_rejected} 로그와 "자동 급여 토글이 기기에 안 먹는다" 뿐이다.
 *
 * @param feeder 예약 급여 실행 허용 여부. {@code tank_setting.auto_control_feed} 그대로다
 */
public record FeederAutoFeedMessage(boolean feeder) {
}
