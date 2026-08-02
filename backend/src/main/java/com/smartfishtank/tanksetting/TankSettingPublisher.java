package com.smartfishtank.tanksetting;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 자동제어 설정을 하드웨어에 내려보낼 자리. <b>지금은 아무것도 하지 않는다(의도된 no-op).</b>
 *
 * <p>원래대로면 설정 저장 뒤 {@code smartfishtank/e205/control/config} 로 retained 발행을
 * 해야 Pico 가 받는다. 2026-08-01 실측 결과 <b>세 가지가 각각 독립적으로 막고 있다.</b>
 *
 * <h2>① 브로커가 거부한다 — 토픽이 ACL 에 없다</h2>
 * {@code smartfishtank/e205/control/config} 는 EC2 aclfile 에 없어 {@code backend_e205} 에
 * 쓰기 권한이 없다. 리포지토리 전체를 봐도 이 문자열은
 * {@code smartFishTank_HW/topics.py} 한 곳뿐이고 {@code infra/mosquitto/acl} 사본에도 없다.
 * <b>더 나쁜 것은 그 사본 머리말이 "EC2 정본 기준일 2026-07-24 — 아직 v1" 이라는 점이다.</b>
 * {@code [v2.0 선반영]} 표시가 붙은 줄들은 EC2 에 아직 없으므로,
 * 이름을 {@code config/runtime} 으로 맞춰도 EC2 에서는 마찬가지로 버려진다.
 * <b>ACL 을 여는 일은 한 줄 추가가 아니라 v2.0 전체 반영이다.</b>
 *
 * <p>그리고 ACL 위반은 <b>아무 신호가 없다</b> — {@link com.smartfishtank.mqtt.MqttTopics}
 * 머리말대로 브로커는 조용히 버린다. 발행 코드를 넣어 두면 "동작하는 것처럼 보이는데
 * 아무 일도 안 일어나는" 상태가 된다. 그래서 자리만 만들고 호출을 넣지 않았다.
 *
 * <h2>② 받을 쪽이 없다 — Pico 가 구독하지 않는다</h2>
 * {@code smartFishTank_HW/main.py} 에 {@code subscribe} 호출이 <b>0건</b>이다.
 * 열려 있는 하드웨어 브랜치 네 건(-213 · -214 · -215 · -217)도 전부 0건이며,
 * <b>제목이 바로 이 계약인 -213(auto-control-config-contract)조차 그렇다.</b>
 * {@code control_config.py} 를 import 하는 곳은 {@code auto_control_runtime.py} 하나인데
 * <b>그 파일을 import 하는 곳이 0건</b>이라, 자동제어 계층 전체가 펌웨어에서 끊어져 있다.
 *
 * <p><b>이 일을 맡은 티켓이 {@code S15P11E205-199}(자동제어 MQTT · 메인 펌웨어 통합)이고
 * 2026-08-03 기준 아직 To Do 다.</b> 즉 지금 발행을 켜도 받는 쪽이 생기지 않는다 —
 * 이 메서드를 켜는 것은 -199 가 끝난 뒤의 일이다.
 *
 * <h2>③ 이름뿐 아니라 페이로드 계약이 다르다</h2>
 * 우리 {@link com.smartfishtank.mqtt.MqttTopics#configRuntime()} 은
 * {@code config/runtime} 을, 하드웨어는 {@code control/config} 를 쓴다. 이름 합의가 안 된
 * 상태라 <b>새 상수를 만들지 않았고 {@code MqttTopics} 도 수정하지 않았다.</b>
 *
 * <p>그런데 이름만의 문제가 아니다. {@code configRuntime()} javadoc 은 그 토픽이
 * "어종별 <b>임계값</b>·자동제어·주기" 를 싣는다고 하는데, {@code control_config.py} 는
 * 임계값을 펌웨어 상수로 고정하고 불리언 4개만 받는다. 2026-08-02 결론
 * (판정 임계값은 백엔드 소유, 제어 동작점은 펌웨어 상수 소유 — 서로 층이 다르다)에 따르면
 * <b>낡은 쪽은 {@code configRuntime()} 의 javadoc 이다.</b> 계약을 정리할 때
 * 하드웨어를 우리에게 맞추는 게 아니라 우리 javadoc 을 하드웨어에 맞춰야 한다.
 *
 * <h2>나중에 붙이는 방법</h2>
 * ACL 이 열리고 펌웨어가 구독을 붙이면 아래 메서드 본문에 한 줄이면 된다.
 * <pre>
 * mqttClientManager.publish(&lt;합의된 토픽&gt;,
 *                           objectMapper.writeValueAsString(TankSettingResponse.of(settings)),
 *                           true);   // retained — Pico 재부팅 시 복원되어야 한다
 * </pre>
 * 페이로드는 {@code {"autoControl":{...}}} 그대로다.
 * {@link TankSettingResponse} 에 최상위 필드를 추가하면 안 되는 이유가 이것이다.
 *
 * <p><b>⚠️ 남은 설계 부채</b> — 토픽에 어항 식별자가 없다.
 * {@code MqttTopics} 의 {@code BASE} 는 {@code smartfishtank/e205} 이고 {@code e205} 는
 * 팀 코드라 {@code tank_id} 와 무관하다(그쪽 javadoc 이 명시한다). 어항이 2대가 되는 순간
 * <b>마지막 PUT 이 전체 어항의 하드웨어 설정을 덮어쓴다.</b> DB 는 어항별로 정확히 나뉘므로
 * 저장·조회는 옳다. 발행을 붙이는 쪽이 토픽 계약을 먼저 고쳐야 한다.
 */
@Slf4j
@Component
public class TankSettingPublisher {

    /**
     * 의도적 no-op. 이유는 클래스 javadoc 참조.
     *
     * <p>반드시 트랜잭션 <b>바깥</b>에서 호출한다({@link TankSettingService} 참조).
     * 지금은 아무것도 안 하니 상관없어 보이지만, 이 자리를 트랜잭션 안에 두면
     * 나중에 실제 발행 한 줄을 넣는 순간 <b>롤백돼도 이미 나간 상태</b>가 된다.
     * retained 발행이라 잘못된 값이 브로커에 영구히 남는다.
     * 자리를 잘못 잡은 seam 은 도움이 아니라 함정이다.
     */
    public void publishAutoControl(Long tankId, AutoControlSettings settings) {
        log.debug("[MQTT] 자동제어 설정 발행 생략 (ACL 미개방 · 펌웨어 미구독): tankId={}", tankId);
    }
}
