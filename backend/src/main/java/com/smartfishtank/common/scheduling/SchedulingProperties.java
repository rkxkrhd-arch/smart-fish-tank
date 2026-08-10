package com.smartfishtank.common.scheduling;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 주기 작업 설정 바인딩 (prefix {@code scheduling}).
 *
 * <h2>왜 {@code spring.task.scheduling.pool.size} 를 쓰지 않았나</h2>
 *
 * 그 값의 <b>기본이 1</b> 이다. 아무도 설정하지 않으면 스케줄러가 단일 스레드로 돌고,
 * 그러면 {@code S15P11E205-228} 의 롤업 배치가 몇 초를 잡아먹는 동안 기기 감시 틱이 통째로 밀린다.
 * 기본값이 위험한 쪽으로 기울어 있는 설정은 명시적으로 덮는 편이 낫다 —
 * "설정하지 않으면 고장난다" 는 언젠가 반드시 잊힌다.
 *
 * <h2>왜 {@code application.yml} 에 넣지 않았나</h2>
 *
 * 그 파일은 헤더에 적혀 있듯 {@code -42} 가 소유하는 공유 파일이고 리베이스 충돌이 가장 잦다.
 * {@link com.smartfishtank.alert.AlertProperties} 가 같은 이유로 이미 yml 없이 기본값만 두고 있다.
 * Spring 의 relaxed binding 이 환경변수 {@code SCHEDULING_POOLSIZE} 를 그대로 받아준다.
 *
 * <p>⚠️ 속성 이름에 하이픈을 넣지 마라. relaxed binding 이 비교할 때 하이픈을 지워버려
 * {@code pool-size} 는 환경변수가 {@code SCHEDULING_POOLSIZE} 가 된다 — 이름만 헷갈리고 얻는 게 없다.
 *
 * @param poolSize 스케줄러 스레드 수. 기본 3 = 기기 감시({@code -230}) + 롤업({@code -228})
 *                 + 급여 예약({@code -195}). 작업이 늘면 여기를 올린다
 */
@ConfigurationProperties(prefix = "scheduling")
public record SchedulingProperties(@DefaultValue("3") int poolSize) {
}
