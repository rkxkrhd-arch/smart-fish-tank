package com.smartfishtank.graph.domain;

import java.time.LocalDateTime;

/**
 * 시각이 붙은 부분 집계 한 조각. <b>{@link Aggregate} 에 "어느 버킷인가" 만 얹은 것</b>이다.
 *
 * <p>본문 그래프는 요약과 달리 <b>구간 하나가 아니라 칸 여러 개</b>를 돌려줘야 한다.
 * 칸마다 쿼리를 날리면 10칸에 10번이라 N+1 이므로, 조회 계층은 <b>1시간 단위 행 목록</b>을
 * 한 번에 받아 온다.
 *
 * <p><b>왜 항상 1시간 단위인가</b> — 일 그래프도 여기서 만든다.
 * {@code DAY} 는 SQL 에서 자르지 않고 <b>자바에서</b> 1시간 조각 24개를
 * {@link Aggregate#merge} 로 접어 하루로 만든다. 이유가 둘이다.
 * <ul>
 *   <li>일 경계가 <b>KST 자정</b>이라 SQL 로 자르려면 {@code +9시간} 보정이 쿼리마다 붙는다.
 *       {@code GraphInterval.truncate} 에 이미 그 규칙이 있는데 SQL 에 한 벌 더 두면
 *       두 곳이 갈라진다.</li>
 *   <li>{@link Aggregate} 가 평균이 아니라 <b>합</b>을 들고 다녀 결합법칙을 만족한다.
 *       그래서 몇 조각을 어떤 순서로 접든 가중평균이 정확히 나온다 — 이 자료형이
 *       애초에 그 목적으로 만들어졌다({@code Aggregate} javadoc).</li>
 * </ul>
 *
 * @param bucketStart 1시간 버킷의 시작 시각(UTC). 원본은 {@code received_at}(비전은 {@code detected_at})을
 *                    절삭한 값이고 롤업은 {@code bucket_start} 컬럼 그대로다.
 *                    ⚠️ {@code measured_at} 이 아니다 — 기기 시계가 +9시간 미래다.
 */
public record BucketAggregate(LocalDateTime bucketStart, Aggregate aggregate) {
}
