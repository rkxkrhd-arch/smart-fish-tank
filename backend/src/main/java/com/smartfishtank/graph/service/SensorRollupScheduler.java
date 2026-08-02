package com.smartfishtank.graph.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

/**
 * {@link SensorRollupService} 를 <b>언제</b> 부를지만 담당한다.
 *
 * <p>로직과 트리거를 나눈 이유 — 시각을 인자로 넘기면 서비스가 시계에 의존하지 않아
 * <b>컨테이너도 스프링 컨텍스트도 없이</b> 단위 테스트할 수 있다. 메모리 규율(설계서 §1.6) 때문에
 * 이게 실질적인 제약이다.
 *
 * <p><b>스케줄러 인프라는 {@code common/scheduling/SchedulingConfig}(-230) 것을 그대로 탄다.</b>
 * 그 파일을 고칠 필요가 없고 고쳐서도 안 된다 — {@code @EnableScheduling} 과
 * {@code TaskScheduler} 빈(풀 크기 지정)이 거기 있다. 여기는 {@code @Scheduled} 메서드만 얹는다.
 * 스레드가 모자라면 {@code SCHEDULING_POOLSIZE} 를 올린다.
 *
 * <p>(초기에 {@code graph/config/GraphSchedulingConfig} 를 따로 뒀다가 -230 이 공용 인프라를
 * 세운 뒤 지웠다. {@code @EnableScheduling} 이 두 개여도 무해하지만, 기본 단일 스레드 스케줄러와
 * -230 의 풀 중 어느 쪽이 쓰이는지 헷갈릴 여지를 남길 이유가 없다.)
 *
 * <p>⚠️ <b>이 클래스는 부팅해야만 동작이 확인된다.</b> {@code @Scheduled}·{@code ApplicationReadyEvent}
 * 는 컴파일로 검증되지 않는다.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class SensorRollupScheduler {

    private final SensorRollupService sensorRollupService;

    /**
     * 매 시간 잡이 다시 훑는 구간. 한 시간이 아니라 <b>넉넉히</b> 잡는다.
     *
     * <p>멱등한 upsert 라 겹쳐 집계해도 결과가 같고, 앱이 잠깐 죽었다 살아난 구간을
     * 다음 실행이 자동으로 메운다. 1시간으로 줄이면 재시작 한 번에 구멍이 남는다.
     */
    @Value("${sensor.rollup.lookback-hours:6}")
    private long lookbackHours;

    /**
     * 기동 시 원본 전 구간 재집계를 할지.
     *
     * <p>끄는 스위치를 둔 이유 — 원본이 커지면 기동이 느려질 수 있고, 관제탑이 이 동작을
     * "백필 금지" 로 해석할 여지가 있어서다(내 해석은 아니다 — {@code rebuildAllFromRaw} 주석 참조).
     * <b>코드를 고치지 않고 설정만으로 끌 수 있게</b> 해 둔다.
     */
    @Value("${sensor.rollup.rebuild-on-startup:true}")
    private boolean rebuildOnStartup;

    /**
     * 정시 5분 뒤에 직전 시간들을 집계한다.
     *
     * <p>정각이 아니라 5분 뒤인 이유 — 정각 직전에 수신된 행이 트랜잭션 커밋을 마칠 여유를 준다.
     * 어차피 멱등이라 놓쳐도 다음 실행이 덮지만, 첫 조회에 구멍이 보이는 것을 줄인다.
     *
     * <p>단일 인스턴스 전제라 분산락(ShedLock)을 걸지 않았다. 인스턴스를 늘리면
     * 같은 구간을 여러 번 upsert 하게 되는데 <b>결과는 같다</b>(멱등). 다만 낭비이므로
     * 그때 ShedLock 을 붙이는 것이 맞다.
     */
    @Scheduled(cron = "${sensor.rollup.cron:0 5 * * * *}")
    public void rollUpHourly() {
        try {
            sensorRollupService.rollUpClosedHours(
                    LocalDateTime.now(ZoneOffset.UTC), Duration.ofHours(lookbackHours));
        } catch (Exception e) {
            // 스케줄 잡에서 예외가 새면 다음 실행까지 죽는 구현체가 있다. 삼키고 로그만 남긴다 —
            // 멱등이라 다음 실행이 같은 구간을 다시 덮는다.
            log.error("[rollup] 시간별 롤업 실패. 다음 실행이 같은 구간을 다시 덮는다", e);
        }
    }

    /**
     * 기동 직후 원본 전 구간을 롤업으로 재구성한다.
     *
     * <p>{@code ApplicationReadyEvent} 를 쓰는 이유 — {@code @PostConstruct} 는 DataSource·트랜잭션
     * 인프라가 아직 다 뜨기 전에 불릴 수 있다.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void rebuildOnStartup() {
        if (!rebuildOnStartup) {
            log.info("[rollup] 기동 재집계 비활성화됨 (sensor.rollup.rebuild-on-startup=false)");
            return;
        }
        try {
            sensorRollupService.rebuildAllFromRaw(LocalDateTime.now(ZoneOffset.UTC));
        } catch (Exception e) {
            // 🔴 여기서 예외를 던지면 앱 기동 자체가 실패한다. 롤업은 조회 편의를 위한 것이지
            //    기동의 전제조건이 아니다 — 실패해도 앱은 떠야 하고, 시간별 잡이 곧 메운다.
            log.error("[rollup] 기동 재집계 실패. 앱은 계속 뜬다. 시간별 잡이 메운다", e);
        }
    }
}
