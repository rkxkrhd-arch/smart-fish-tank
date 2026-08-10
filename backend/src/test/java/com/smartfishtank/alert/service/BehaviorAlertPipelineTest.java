package com.smartfishtank.alert.service;

import com.smartfishtank.alert.domain.Alert;
import com.smartfishtank.alert.domain.AlertDirection;
import com.smartfishtank.alert.domain.JudgeState;
import com.smartfishtank.alert.domain.Stage;
import com.smartfishtank.notification.dto.AlertNotification;
import com.smartfishtank.notification.entity.NotificationType;
import com.smartfishtank.notification.entity.Severity;
import com.smartfishtank.notification.service.AlertNotifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * AI 행동 전이 판정({@code S15P11E205-259}).
 *
 * <p>{@link JudgeStateStore} 는 mock 이지만 <b>실제로 값을 보관</b>하게 해 둔다.
 * 연속 투입 시나리오를 보려면 상태가 실제로 이어져야 한다 — {@code AlertPipelineTest} 와 같은 방식이다.
 *
 * <h2>이 테스트가 지키는 것</h2>
 *
 * <pre>
 * 전이할 때만 낸다        같은 값이 이어지면 알림이 없다(지속 알림 없음)
 * 모르는 값은 침묵        "false"·null·모르는 문자열이 NORMAL 로 접히지 않는다
 * 방향을 잃지 않는다      LOW→DOWN · HIGH→UP · NORMAL→없음
 * 예외가 새지 않는다      호출자가 Paho 콜백이라 새면 MQTT 가 끊긴다
 * </pre>
 */
class BehaviorAlertPipelineTest {

    private static final long TANK_ID = 1L;

    private JudgeStateStore stateStore;
    private AlertRecorder alertRecorder;
    private AlertNotifier notifier;
    private BehaviorAlertPipeline pipeline;

    /** mock 뒤에 붙는 실제 저장소. 행동은 어항당 한 칸이라 홀더 하나면 된다. */
    private JudgeState state;

    private List<AlertNotification> sent;
    private long savedAlertId;

    @BeforeEach
    void setUp() {
        stateStore = mock(JudgeStateStore.class);
        alertRecorder = mock(AlertRecorder.class);
        notifier = mock(AlertNotifier.class);
        pipeline = new BehaviorAlertPipeline(stateStore, alertRecorder, notifier);

        state = null;
        sent = new ArrayList<>();
        savedAlertId = 0;

        doAnswer(call -> sent.add(call.getArgument(0)))
                .when(notifier).notifyDelivered(any(), anyBoolean());

        when(stateStore.readBehavior(anyLong())).thenAnswer(call -> Optional.ofNullable(state));
        doAnswer(call -> state = call.getArgument(1))
                .when(stateStore).writeBehavior(anyLong(), any());

        // alertId 는 DB 가 채우는 값이라 setter 가 없다. null 로 두면 payload 의 alertId 검증이 불가능하다.
        when(alertRecorder.record(any(Alert.class), any())).thenAnswer(call -> {
            Alert alert = call.getArgument(0);
            ReflectionTestUtils.setField(alert, "alertId", ++savedAlertId);
            return alert;
        });
    }

    // ---------- 유실 대응 ----------

    @Test
    @DisplayName("직전 없음 + NORMAL 이면 무시한다 — 재시작할 때마다 '정상으로 돌아왔습니다' 가 뜨면 안 된다")
    void firstNormalIsIgnored() {
        pipeline.process(TANK_ID, "NORMAL");

        verify(notifier, never()).notifyDelivered(any(), anyBoolean());
        verify(alertRecorder, never()).record(any(), any());
        assertThat(state).as("발송하지 않았으면 상태도 남기지 않는다").isNull();
    }

    @Test
    @DisplayName("직전 없음 + LOW 면 발송한다 — 진행 중인 이상을 놓치지 않는다")
    void firstLowIsSent() {
        pipeline.process(TANK_ID, "LOW");

        AlertNotification n = onlySent();
        assertThat(n.type()).isEqualTo(NotificationType.BEHAVIOR_ABNORMAL);
        assertThat(n.severity()).isEqualTo(Severity.WARNING);
        assertThat(n.extra()).containsEntry("grade", "LOW").containsEntry("direction", "DOWN");
        assertThat(state.sev()).isEqualTo("LOW");
    }

    // ---------- 전이 ----------

    @Test
    @DisplayName("LOW 가 이어지면 알림이 없다 — 지속 알림을 만들지 않는다")
    void sameLevelDoesNotNotify() {
        pipeline.process(TANK_ID, "LOW");
        sent.clear();

        pipeline.process(TANK_ID, "LOW");
        pipeline.process(TANK_ID, "LOW");

        assertThat(sent).as("등급이 그대로면 문장이 글자까지 같아 보낼 정보가 없다").isEmpty();
    }

    @Test
    @DisplayName("이상이 이어지는 동안 TTL 을 연장한다 — 1시간을 넘기면 최초 발생으로 오판된다")
    void sustainedAbnormalTouchesTtl() {
        pipeline.process(TANK_ID, "LOW");
        pipeline.process(TANK_ID, "LOW");

        verify(stateStore).touch(TANK_ID);
    }

    @Test
    @DisplayName("정상이 이어질 때는 TTL 을 붙잡지 않는다")
    void sustainedNormalDoesNotTouch() {
        pipeline.process(TANK_ID, "NORMAL");
        pipeline.process(TANK_ID, "NORMAL");

        verify(stateStore, never()).touch(anyLong());
    }

    @Test
    @DisplayName("LOW → NORMAL 은 해소 알림이다 — 방향이 없다")
    void recoveryIsSent() {
        pipeline.process(TANK_ID, "LOW");
        sent.clear();

        pipeline.process(TANK_ID, "NORMAL");

        AlertNotification n = onlySent();
        assertThat(n.type()).isEqualTo(NotificationType.BEHAVIOR_RECOVERED);
        assertThat(n.severity()).isEqualTo(Severity.INFO);
        assertThat(n.extra()).containsEntry("stage", "NORMAL").doesNotContainKey("direction");
        assertThat(state.sev()).isEqualTo("NORMAL");
    }

    @Test
    @DisplayName("LOW → HIGH 도 전이다 — 조치가 정반대라 방향이 바뀌어야 한다")
    void lowToHighIsTransition() {
        pipeline.process(TANK_ID, "LOW");
        sent.clear();

        pipeline.process(TANK_ID, "HIGH");

        assertThat(onlySent().extra()).containsEntry("grade", "HIGH").containsEntry("direction", "UP");
    }

    @Test
    @DisplayName("저장된 행에 방향이 남는다 — 목록 API 가 이 값으로 제목을 다시 만든다")
    void savedRowKeepsDirection() {
        pipeline.process(TANK_ID, "LOW");

        ArgumentCaptor<Alert> captor = ArgumentCaptor.forClass(Alert.class);
        verify(alertRecorder).record(captor.capture(), any());

        Alert saved = captor.getValue();
        assertThat(saved.getDirection()).isEqualTo(AlertDirection.DOWN);
        assertThat(saved.getStage()).isEqualTo(Stage.CAUTION);
        assertThat(saved.getSensorType()).as("비전 결과라 센서 축이 없다").isNull();
        assertThat(saved.getMeasuredValue()).as("activity_level 은 척도가 아니라 넣지 않는다").isNull();
    }

    @Test
    @DisplayName("푸시 제목이 목록 API 가 만들 제목과 같다 — 배너와 알림함이 다른 말을 하면 안 된다")
    void titleMatchesListApi() {
        pipeline.process(TANK_ID, "LOW");

        assertThat(onlySent().title()).isEqualTo("활동량이 크게 줄었습니다");
    }

    // ---------- 모르는 값 ----------

    @Test
    @DisplayName("모르는 값은 NORMAL 로 접히지 않는다 — 접으면 회복 알림이 잘못 나간다")
    void unknownValuesAreSilent() {
        // "false" 는 AI 가 옛 boolean 계약으로 보낼 때 실제로 들어오는 값이다.
        for (String raw : new String[]{null, "", "  ", "false", "true", "ERRATIC", "LO"}) {
            pipeline.process(TANK_ID, raw);
        }

        verify(notifier, never()).notifyDelivered(any(), anyBoolean());
        verify(alertRecorder, never()).record(any(), any());
        verify(stateStore, never()).writeBehavior(anyLong(), any());
        assertThat(state).isNull();
    }

    @Test
    @DisplayName("이상이 이어지던 중 모르는 값이 와도 상태를 지우지 않는다")
    void unknownValueKeepsPreviousState() {
        pipeline.process(TANK_ID, "LOW");
        sent.clear();

        pipeline.process(TANK_ID, "false");

        assertThat(state.sev()).as("직전 판정이 그대로 남아야 다음 전이가 제대로 잡힌다").isEqualTo("LOW");
        assertThat(sent).isEmpty();
    }

    @Test
    @DisplayName("대소문자와 공백은 봐준다 — 다른 팀이 발행하는 값이라 한 칸 느슨하다")
    void parseIsLenient() {
        pipeline.process(TANK_ID, " low ");

        assertThat(onlySent().extra()).containsEntry("grade", "LOW");
    }

    // ---------- 실패 대응 ----------

    @Test
    @DisplayName("Redis 를 못 읽으면 발송하되 쿨타임을 우회하지 않는다 — 억제기를 2차 방어선으로 남긴다")
    void unreadableStateSkipsCooldownBypass() {
        when(stateStore.readBehavior(anyLong())).thenThrow(new QueryTimeoutException("redis down"));

        pipeline.process(TANK_ID, "LOW");

        ArgumentCaptor<Boolean> bypass = ArgumentCaptor.forClass(Boolean.class);
        verify(notifier).notifyDelivered(any(), bypass.capture());
        assertThat(bypass.getValue()).isFalse();
    }

    @Test
    @DisplayName("어디서 터져도 예외가 밖으로 나가지 않는다 — 새면 Paho 가 연결을 끊는다")
    void neverThrows() {
        doThrow(new IllegalStateException("boom"))
                .when(alertRecorder).record(any(), any());

        assertThatCode(() -> pipeline.process(TANK_ID, "LOW")).doesNotThrowAnyException();
    }

    private AlertNotification onlySent() {
        assertThat(sent).hasSize(1);
        return sent.get(0);
    }
}
