package com.smartfishtank.graph.domain;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 등급형(암모니아) 버킷 한 조각. {@link BucketAggregate} 의 등급판이다.
 *
 * <p><b>평균이 없다.</b> 등급은 평균이 성립하지 않는다 — SAFE 와 ALARM 의 평균이 ALERT 라는 것은
 * 물리적 의미가 없고, 사용자가 알고 싶은 것은 "그 구간에 가장 위험했던 단계" 다.
 * 그래서 대표값이 {@link #maxValue} 하나뿐이고, 하루로 접을 때도 <b>최댓값끼리 다시 최댓값</b>을
 * 취하면 끝이다(결합법칙이 성립한다).
 *
 * @param bucketStart 1시간 버킷의 시작 시각(UTC).
 * @param maxValue    그 버킷의 최고 등급 서수({@link com.smartfishtank.sensor.entity.AmmoniaLevel#level()}).
 *                    행이 없으면 이 레코드 자체가 만들어지지 않는다 — <b>{@code null} 을 담지 않는다.</b>
 * @param count       그 버킷에 실제로 들어온 원본 행 수. 롤업에서는 {@code SUM(sample_count)} 다
 *                    (행 수를 세면 시간 개수가 나와 자릿수가 어긋난다).
 */
public record BucketLevel(LocalDateTime bucketStart, BigDecimal maxValue, long count) {
}
