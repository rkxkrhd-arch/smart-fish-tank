package com.smartfishtank.sensor.repository;

import com.smartfishtank.sensor.entity.SensorReading;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * {@code sensor_reading} 저장·조회.
 *
 * <p><b>구현 클래스를 만들지 않는다.</b> Spring Data JPA 가 부팅 시 이 인터페이스를 스캔해
 * 프록시 구현체를 만들어 빈으로 등록한다. 그래서 인터페이스 하나가 곧 리포지토리다.
 *
 * <p>지금은 <b>저장만</b> 필요하다. 조회 메서드는 그래프 API 작업에서 추가한다 —
 * 미리 만들어 두면 쓰이지 않는 쿼리가 쌓이고, 파티션 프루닝을 고려하지 않은 조회가
 * 나중에 성능 문제로 돌아온다.
 */

// ─────────────────────────────────────────────────────────────────────────────
// TODO 1. 이 인터페이스가 JpaRepository 를 상속하게 하라.
//
//   제네릭 두 자리가 무엇인지 정확히 알고 쓸 것:
//     첫째 — 다룰 엔티티 타입
//     둘째 — 그 엔티티의 @Id 필드 타입    ← 엔티티가 아니다. 헷갈리기 쉽다
//
//   SensorReading 의 @Id 는 무슨 타입이었나? (원시 타입이 아니었던 이유도 같이 떠올려 보라)
//
//   import 는 org.springframework.data.jpa.repository.JpaRepository
//
// ⚠️ 상속하는 순간 Spring Data 가 부팅 시 엔티티 메타모델을 검증한다.
//    @Id 가 없거나 제네릭 두 번째가 실제 @Id 타입과 다르면 여기서 부팅이 막힌다.
//    이게 부팅 체크포인트 ① 의 관문이다.
//
// ⚠️ 메서드를 하나도 안 만들어도 saveAll·findById·findAll 등은 이미 다 들어 있다.
//    직접 선언하지 말 것 — 이미 있는 걸 또 쓰면 재정의가 되고, 시그니처가 조금이라도
//    다르면 Spring Data 가 그걸 "쿼리 메서드 이름"으로 해석하려다 실패한다.
//
// 💡 알아둘 대가: SensorReading 은 @GeneratedValue(IDENTITY) 다. 그래서 saveAll(5건)이
//    JDBC 배치 1번이 아니라 INSERT 5번으로 나간다 — DB 가 채번한 id 를 알아내려면
//    Hibernate 가 INSERT 를 하나씩 즉시 실행해야 하기 때문이다.
//    5초에 5행이라 문제없지만, "왜 배치가 안 되지?" 를 나중에 겪지 않도록 알아두라.
// ─────────────────────────────────────────────────────────────────────────────
public interface SensorReadingRepository extends JpaRepository<SensorReading, Long> {
}
