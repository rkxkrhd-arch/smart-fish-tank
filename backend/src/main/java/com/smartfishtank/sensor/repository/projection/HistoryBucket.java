package com.smartfishtank.sensor.repository.projection;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * {@code findHistoryBuckets} 의 집계 결과를 받는 인터페이스 프로젝션.
 *
 * <p>컬럼 구성이 {@code sensor_reading_1m}/{@code _1h}/{@code _1d} 롤업 테이블과 같다
 * ({@code bucket_start}/{@code avg_value}/{@code min_value}/{@code max_value}/{@code sample_count}).
 * 나중에 소스를 롤업 테이블로 바꿔도 이 인터페이스와 응답 DTO 는 그대로 쓸 수 있다.
 *
 * <p>{@code AVG()} 는 MySQL 에서 DECIMAL 입력에 대해 DECIMAL 을 돌려주므로 BigDecimal 로 받는다.
 * double 로 받으면 수온 23.12 가 23.119999... 로 흔들린다.
 */
public interface HistoryBucket {

    LocalDateTime getBucket();

    BigDecimal getAvgValue();

    BigDecimal getMinValue();

    BigDecimal getMaxValue();

    long getSampleCount();
}
