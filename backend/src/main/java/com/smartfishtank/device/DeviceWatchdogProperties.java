package com.smartfishtank.device;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 기기 생존 감시 설정 (prefix {@code watchdog}).
 *
 * <p>🔴 <b>여기의 "임계" 는 시간이지 센서값이 아니다.</b> 수질 임계(도감 범위 ± 여유폭)는
 * {@link com.smartfishtank.alert.AlertProperties} 와 {@code SpeciesThresholdResolver} 의 것이고
 * 이 클래스는 그 계산에 관여하지 않는다. 이름이 비슷해 보여도 타입부터 다르다 —
 * 여기는 {@link Duration}, 저기는 {@code BigDecimal} 이다.
 *
 * <p>{@code application.yml} 에 넣지 않는 이유는 {@code AlertProperties} 와 같다 —
 * 그 파일은 {@code -42} 소유의 공유 파일이고 리베이스 충돌이 가장 잦다.
 * 환경변수로 재배포 없이 조정된다.
 *
 * <p>⚠️ 속성 이름에 하이픈을 쓰지 않는다. relaxed binding 이 하이픈을 지우고 비교하므로
 * {@code pico.threshold} 는 {@code WATCHDOG_PICO_THRESHOLD} 로 깔끔하게 떨어지지만
 * {@code pico.offline-threshold} 는 {@code WATCHDOG_PICO_OFFLINETHRESHOLD} 가 된다.
 *
 * <h2>여기 없는 두 값 — {@code interval} 과 {@code warmup}</h2>
 *
 * 점검 주기와 부팅 후 유예는 {@code @Scheduled} 애너테이션이 읽는다. 애너테이션 인자는
 * 컴파일 상수여야 해서 바인딩된 record 를 참조할 수 없고, 문자열 플레이스홀더
 * ({@code "${watchdog.interval:60s}"})로만 쓸 수 있다. {@code DeviceWatchdogScheduler} 에 있다.
 *
 * @param enabled  꺼두면 스케줄러가 즉시 반환한다. <b>로컬에서 {@code mqtt.enabled=false} 로
 *                 개발할 때 켜두면 아무것도 수신되지 않아 전부 오프라인으로 보인다</b> —
 *                 FCM 은 기본이 꺼져 있어 푸시는 안 나가지만 {@code alert} 행은 쌓인다
 * @param recovery 복구 알림 발송 여부. 오프라인 감지와 독립적으로 끌 수 있게 나눴다 —
 *                 복구 알림은 {@code NotificationType.DEVICE_ONLINE} 신설이 선행돼야 하므로
 *                 그 승인이 늦어져도 오프라인 감지만 먼저 배포할 수 있다
 */
@ConfigurationProperties(prefix = "watchdog")
public record DeviceWatchdogProperties(
        @DefaultValue("true") boolean enabled,
        @DefaultValue("true") boolean recovery,
        @DefaultValue Pico pico,
        @DefaultValue Jetson jetson) {

    /**
     * Pico(센서 모듈). 근거는 {@code sensor_reading.received_at} 이다.
     *
     * @param threshold 이만큼 값이 없으면 오프라인. <b>기본 15분</b> — 2026-07-30 실측에서
     *                  Pico 의 정상 끊김 구간이 8~9분(사이클 11~12분)이었다. 여유 6분을 얹었다.
     *                  5초 주기이므로 <b>연속 180샘플 결측</b>이라 오해의 여지가 없다.
     *                  <p>10분으로 내리면 정상 깜빡임에 걸려 하루 24건이 나가고, 그 시점에
     *                  사용자가 하는 행동은 알림 끄기다. 그러면 암모니아 경보도 함께 잃는다.
     * @param tanks     Pico 가 실제로 붙어 있는 어항. <b>기본 {@code [1]}</b> —
     *                  {@code TelemetryService.DEMO_TANK_ID} 가 {@code 1L} 하드코딩이고
     *                  telemetry payload 에 어항 식별자가 없어서, 지금 Pico 가 있는 어항은
     *                  하나뿐이다. 설정에 적는 것은 거짓이 아니라 사실의 명시다.
     *                  <p>🔴 <b>이 목록이 왜 필요한가</b> — 온보딩({@code -221})이 사용자마다
     *                  어항을 만든다. 전 어항을 감시하면 하드웨어가 한 번도 붙은 적 없는 어항까지
     *                  "기기 연결 끊김" 이 나간다. <b>살아 있던 것을 본 적이 있어야 죽었다고
     *                  말할 수 있다.</b> Jetson 은 {@code device} 행이 그 증거 역할을 하지만
     *                  Pico 는 {@code device} 테이블에 행이 아예 없어서 설정이 그 자리를 대신한다.
     *                  <p>telemetry 가 진짜 {@code tankId} 를 싣게 되면 이 설정을 지우고
     *                  {@code device} 테이블 조회로 바꾼다
     */
    public record Pico(
            @DefaultValue("15m") Duration threshold,
            @DefaultValue("1") List<Long> tanks) {
    }

    /**
     * Jetson(카메라 모듈). 근거는 {@code device.last_seen_at} 이다.
     *
     * @param threshold 이만큼 heartbeat 가 없으면 오프라인. <b>기본 5분</b> — 실측에서
     *                  Jetson 은 4~7분마다 재접속하되 30~80초 안에 복구됐다. 30초 주기이므로
     *                  <b>연속 10회 결측</b>이고, 관측된 최대 단절(80초)의 3배가 넘는다
     */
    public record Jetson(@DefaultValue("5m") Duration threshold) {
    }
}
