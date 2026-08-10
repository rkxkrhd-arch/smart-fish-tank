package com.smartfishtank.tanksetting;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartfishtank.mqtt.MqttClientManager;
import com.smartfishtank.mqtt.MqttTopics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * 자동제어 설정 발행. <b>여기서 고정하는 것은 "준비되기 전엔 쏘지 않는다" 이다</b>(S15P11E205-246).
 *
 * <h2>왜 그게 가장 중요한 계약인가</h2>
 *
 * 브로커는 권한 없는 발행을 <b>조용히 버린다.</b> 예외도 오류 코드도 없다.
 * 그래서 ACL 과 펌웨어 구독이 없는 지금 발행을 켜 두면 로그에는 성공이 찍히고
 * 앱도 저장 성공을 표시하는데 <b>기기만 모르는</b> 상태가 된다.
 * 그걸 사용자가 "자동제어가 켜져 있다" 로 믿으면 어항을 방치하게 된다.
 *
 * <p>즉 이 클래스의 버그는 예외가 아니라 <b>침묵</b>으로 나타난다.
 * 그래서 "안 불렀는지" 를 단언하는 테스트가 "잘 불렀는지" 보다 중요하다.
 *
 * <p>순수 단위 테스트다 — 컨테이너도 스프링 컨텍스트도 없다.
 */
class TankSettingPublisherTest {

    private MqttClientManager mqtt;
    private TankSettingPublisher publisher;

    private static final AutoControlSettings ALL_ON =
            new AutoControlSettings(true, true, true);

    @BeforeEach
    void setUp() {
        mqtt = mock(MqttClientManager.class);
        publisher = new TankSettingPublisher(mqtt, new ObjectMapper());
    }

    /** {@code @Value} 는 스프링이 주입한다. 단위 테스트에서는 직접 심는다. */
    private void enabled(boolean value) {
        ReflectionTestUtils.setField(publisher, "enabled", value);
    }

    @Test
    @DisplayName("🔴 꺼져 있으면 브로커를 아예 건드리지 않는다 — ACL·펌웨어 대기 중의 기본 상태")
    void doesNotPublishWhenDisabled() throws Exception {
        enabled(false);

        publisher.publishAutoControl(1L, ALL_ON);

        verify(mqtt, never()).publish(anyString(), anyString(), anyBoolean());
    }

    @Test
    @DisplayName("켜면 control/config 로 나간다 — config/runtime 이 아니다")
    void publishesToHardwareTopic() throws Exception {
        enabled(true);

        publisher.publishAutoControl(1L, ALL_ON);

        ArgumentCaptor<String> topic = ArgumentCaptor.forClass(String.class);
        verify(mqtt).publish(topic.capture(), anyString(), anyBoolean());

        // 이름은 하드웨어 것을 따른다. topics.py 의 CONTROL_CONFIG 와 같아야 한다.
        assertThat(topic.getValue()).isEqualTo("smartfishtank/e205/control/config");
        assertThat(topic.getValue()).isEqualTo(MqttTopics.controlConfig());
    }

    /**
     * {@code retain=false} 면 Pico 가 재부팅할 때마다 펌웨어 기본값으로 돌아가 사용자의
     * 저장값이 사라진다. 그 기본값은 2026-08-05 부터 전부 켜짐이라(S15P11E205-245),
     * 일부러 끈 축이 다시 켜지는데 화면은 꺼짐으로 남는다 — 아무 오류도 안 난다.
     */
    @Test
    @DisplayName("🔴 retained 로 보낸다 — 아니면 Pico 재부팅에 설정이 사라진다")
    void publishesRetained() throws Exception {
        enabled(true);

        publisher.publishAutoControl(1L, ALL_ON);

        ArgumentCaptor<Boolean> retained = ArgumentCaptor.forClass(Boolean.class);
        verify(mqtt).publish(anyString(), anyString(), retained.capture());

        assertThat(retained.getValue()).isTrue();
    }

    /**
     * 펌웨어 {@code control_config.py} 가 받는 모양 그대로여야 한다.
     * 최상위에 다른 키가 늘면 그쪽 엄격 파서에 걸린다.
     */
    @Test
    @DisplayName("페이로드가 펌웨어 계약 그대로다 — autoControl 아래 불리언 넷")
    void payloadMatchesFirmwareContract() throws Exception {
        enabled(true);

        // 🔴 phAmmonia 한 축이 ph·ammonia 두 키로 펼쳐진다 (S15P11E205-249).
        //    control_config.py:129 가 CONTROL_KEYS 밖의 키를 만나면 메시지 전체를 버리므로
        //    phAmmonia 를 그대로 보낼 수 없다. 이 줄이 그 펼치기를 고정한다.
        publisher.publishAutoControl(1L, new AutoControlSettings(true, false, false));

        ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
        verify(mqtt).publish(anyString(), payload.capture(), anyBoolean());

        assertThat(payload.getValue()).isEqualTo(
                "{\"autoControl\":{\"temperature\":true,\"ph\":false,"
                        + "\"ammonia\":false,\"waterLevel\":false}}");
    }

    @Test
    @DisplayName("🔴 phAmmonia=true 면 ph·ammonia 두 키가 모두 true 다 — 펌웨어가 OR 로 합친다")
    void phAmmoniaExpandsToBothKeys() throws Exception {
        enabled(true);

        publisher.publishAutoControl(1L, new AutoControlSettings(false, true, false));

        ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
        verify(mqtt).publish(anyString(), payload.capture(), anyBoolean());

        // 한쪽만 true 로 보내면 펌웨어의 any() 결과는 같지만 계약이 흐려진다.
        // 두 축이 한 값이라는 사실을 페이로드에 그대로 드러낸다.
        assertThat(payload.getValue()).isEqualTo(
                "{\"autoControl\":{\"temperature\":false,\"ph\":true,"
                        + "\"ammonia\":true,\"waterLevel\":false}}");
    }

    /**
     * 저장은 이미 커밋된 뒤({@code afterCommit})에 부른다. 여기서 던지면 사용자에게 500 이 나가
     * <b>저장은 됐는데 실패했다고 보이는</b> 상태가 된다.
     * retained 발행이라 다음 저장 때 자동으로 만회된다.
     */
    @Test
    @DisplayName("발행이 실패해도 예외를 밖으로 내보내지 않는다 — 저장은 이미 커밋됐다")
    void swallowsPublishFailure() throws Exception {
        enabled(true);
        doThrow(new RuntimeException("broker down"))
                .when(mqtt).publish(anyString(), anyString(), anyBoolean());

        assertThatCode(() -> publisher.publishAutoControl(1L, ALL_ON))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("꺼져 있으면 브로커가 죽어 있어도 아무 일이 없다")
    void disabledDoesNotTouchBrokerEvenWhenBroken() throws Exception {
        enabled(false);
        doThrow(new RuntimeException("broker down"))
                .when(mqtt).publish(anyString(), anyString(), anyBoolean());

        assertThatCode(() -> publisher.publishAutoControl(1L, ALL_ON))
                .doesNotThrowAnyException();
        verify(mqtt, never()).publish(any(), any(), anyBoolean());
    }
}
