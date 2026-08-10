package com.smartfishtank.common.scheduling;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/**
 * 주기 작업 인프라. <b>특정 기능에 묶이지 않은 공용 설정이다.</b>
 *
 * <p>{@code S15P11E205-230}(기기 오프라인 감지)이 처음 필요로 해서 세웠지만,
 * {@code S15P11E205-228}(롤업 배치)과 {@code S15P11E205-195}(급여 예약 실행)이 곧 같은 것을 쓴다.
 * 그 둘은 {@code @Scheduled} 메서드만 추가하면 되고 이 파일을 고칠 필요가 없다 —
 * 스레드가 모자라면 {@code SCHEDULING_POOLSIZE} 만 올린다.
 *
 * <h2>🔴 {@code @EnableScheduling} 을 {@code SmartFishTankApplication} 에 붙이지 마라</h2>
 *
 * 그 파일은 모든 브랜치가 지나가는 공용 파일이라 충돌 지점이다. 여덟 세션이 동시에 도는
 * 지금 특히 그렇다. 별도 {@code @Configuration} 은 컴포넌트 스캔으로 완전히 동일하게 동작하고
 * 충돌 가능성이 0이다.
 *
 * <h2>🔴 {@link TaskScheduler} 빈을 반드시 명시한다</h2>
 *
 * Spring 의 {@code @Scheduled} 기본 스케줄러는 <b>단일 스레드</b>다
 * ({@code spring.task.scheduling.pool.size} 기본 1). 그대로 두면 작업 하나가 늦어질 때
 * 나머지 전부가 그 뒤에 줄을 선다. 지금은 작업이 하나뿐이라 증상이 없고,
 * {@code -228} 이 들어오는 순간 조용히 나빠진다. 그때 원인을 찾기 어렵다.
 *
 * <h2>⚠️ 인스턴스 1대 전제다</h2>
 *
 * 지금 EC2 는 앱 1개(8081)라 중복 실행이 없다. <b>2대로 늘리면 같은 알림이 2배로 나간다</b> —
 * 그때는 ShedLock 같은 분산 락이 필요하다. 지금 넣지 않는 이유는 {@code build.gradle} 이
 * 공유 파일이고 현재 필요가 없기 때문이다. 스케일아웃을 결정하는 사람이 이 주석을 봐야 한다.
 */
@Slf4j
@Configuration
@EnableScheduling
@EnableConfigurationProperties(SchedulingProperties.class)
public class SchedulingConfig {

    /**
     * 종료 시 실행 중인 작업을 기다리는 상한.
     *
     * <p>배포가 롤업 배치를 반쯤 끊고 나가지 않게 한다. 무한정 기다리면 배포가 멈추므로 상한을 둔다.
     */
    private static final int AWAIT_TERMINATION_SECONDS = 20;

    /**
     * 빈 이름을 {@code taskScheduler} 로 둔다 — Spring 이 이 이름을 우선 찾는다.
     * 바꾸면 타입으로 찾는 경로에 의존하게 되고, {@link TaskScheduler} 빈이 하나 더 생기는 순간 깨진다.
     */
    @Bean
    public TaskScheduler taskScheduler(SchedulingProperties properties) {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(properties.poolSize());

        // Paho 수신 스레드("MQTT Call: ...")와 로그에서 구분된다.
        // 주기 작업이 느려졌을 때 어느 스레드가 잡고 있는지 스택 덤프로 바로 보인다.
        scheduler.setThreadNamePrefix("sched-");

        scheduler.setWaitForTasksToCompleteOnShutdown(true);
        scheduler.setAwaitTerminationSeconds(AWAIT_TERMINATION_SECONDS);

        // 🔴 로그만 남기고 다시 던지지 않는다.
        //    여기서 예외를 올려보내면 fixedDelay 작업이 다음 실행을 예약하지 못하고 영구히 멈춘다.
        //    증상이 "조용히 안 돎" 이라 원인 추적이 매우 어렵다(MqttClientManager 가 같은 함정을 문서화한다).
        //    작업 하나의 실패는 그 틱만 버리고, 다음 틱이 다시 시도하게 두는 것이 맞다.
        scheduler.setErrorHandler(t ->
                log.error("[scheduling] 예약 작업이 예외로 끝났다 — 이번 틱만 버리고 계속한다", t));

        return scheduler;
    }
}
