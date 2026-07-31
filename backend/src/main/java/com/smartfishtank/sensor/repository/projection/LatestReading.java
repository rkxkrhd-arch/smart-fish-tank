package com.smartfishtank.sensor.repository.projection;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * {@code findLatestPerSensor} 의 네이티브 결과를 받는 인터페이스 프로젝션.
 *
 * <p>엔티티({@code SensorReading})로 받지 않는 이유 — 엔티티로 받으면 영속성 컨텍스트에
 * 올라가고 {@code id} 같은 필요 없는 컬럼까지 SELECT 해야 한다. 조회 전용이라 프로젝션이 맞다.
 *
 * <p>⚠️ 메서드 이름이 쿼리의 <b>별칭(alias)</b> 과 정확히 대응해야 한다.
 * {@code AS measuredAt} → {@code getMeasuredAt()}. 별칭을 바꾸면 여기도 같이 바꿔야 하고,
 * 어긋나면 <b>부팅이 아니라 호출 시점에</b> 터진다.
 *
 * <p>{@code sensorType} 을 enum 이 아니라 String 으로 받는다 — 네이티브 쿼리는 Hibernate 의
 * enum 변환을 타지 않는다. 변환은 서비스에서 한다.
 */
public interface LatestReading {

    String getSensorType();

    BigDecimal getValue();

    String getUnit();

    String getStatus();

    LocalDateTime getMeasuredAt();

    LocalDateTime getReceivedAt();
}
