# backend — Spring Boot 애플리케이션

> 실행 방법은 [루트 `README.md`](../README.md) 를 보세요. 이 문서는 **코드 구조와 설계 판단**을 다룹니다.

---

## 기술 스택

| 영역 | 사용 기술 |
|---|---|
| 런타임 | Java 21 · Spring Boot 3 |
| 웹 | Spring Web · Validation · Actuator |
| 보안 | Spring Security · JJWT 0.12.6 |
| 데이터 | Spring Data JPA · MySQL 8 · **Flyway** · QueryDSL |
| 캐시 | Spring Data Redis |
| 메시징 | **Eclipse Paho** MQTT v3 1.2.5 |
| 푸시 | Firebase Admin SDK 9.10.0 |
| 문서 | springdoc-openapi 2.8.6 (`/swagger-ui.html`) |
| 테스트 | JUnit 5 · Spring Security Test · Testcontainers |

---

## 패키지 구조

도메인별로 나누고, 도메인 안에서 계층으로 나눕니다.

```
com.smartfishtank
├── sensor/            센서 수신·저장·조회
│   ├── controller     조회 API
│   ├── service        TelemetryService · SensorQueryService
│   ├── mapper         payload → 엔티티 순수 변환
│   ├── entity         SensorReading · SensorType · AmmoniaLevel
│   ├── dto            TelemetryPayload · 응답 DTO · Period
│   └── repository     JPA + 네이티브 쿼리 프로젝션
│
├── ai/                Jetson 비전 결과 · 기기 생존신호
│   ├── service        VisionService · HeartbeatService
│   ├── mapper         VisionMapper
│   ├── entity         VisionResult
│   ├── dto            AiVisionPayload · HeartbeatPayload
│   └── repository     VisionResultRepository · DeviceHeartbeatRepository
│
├── notification/      FCM 푸시
│   ├── controller     PushTokenController
│   ├── service        AlertNotifier · NotificationDeduplicator · PushTokenService
│   ├── infra          FcmSender · FcmConfig · FcmProperties
│   ├── entity         PushToken · NotificationType · Platform
│   └── repository
│
├── species/           어종 도감 (읽기 전용 참조 데이터)
├── livestock/         사육 생물 CRUD
│
├── mqtt/              MQTT 연결·구독·발행 인프라
│   ├── MqttClientManager   연결·재접속·구독·publish
│   ├── MqttTopics          토픽 문자열의 유일한 출처
│   ├── MqttConfig · MqttProperties
│
├── common/
│   ├── config         SecurityConfig · OpenApiConfig
│   ├── exception      BusinessException · ErrorCode · GlobalExceptionHandler
│   └── response       ApiResponse — 전 API 공통 래퍼
│
└── global/security/   JWT 토큰 · 인증 필터 · 기기 API 키 필터
```

**규칙** — 도메인 간 직접 참조를 만들지 않습니다.
필요하면 `common` 으로 올리거나 이벤트로 끊습니다.

---

## 설계 판단

### 스키마는 Flyway 가, 검증은 Hibernate 가

```yaml
spring.jpa.hibernate.ddl-auto: validate
```

**Hibernate 가 테이블을 만들지 않습니다.** 스키마의 정본은
`src/main/resources/db/migration` 의 SQL 파일이고, Hibernate 는 **엔티티가 실제 컬럼과 맞는지 검사만** 합니다.

엔티티 필드가 컬럼과 하나라도 어긋나면 **부팅이 실패**합니다.
불편해 보이지만, 잘못된 매핑이 런타임에 조용히 틀리는 것보다 낫습니다.

```
DECIMAL(10,4)  →  BigDecimal      (Double 아님)
DATETIME(3)    →  LocalDateTime
ENUM 컬럼       →  @Enumerated(EnumType.STRING) 필수
                  안 붙이면 기본값이 ORDINAL 이라 숫자로 저장됩니다
```

### 마이그레이션 파일명 규칙

```
V1__init.sql                              초기 스키마 (20 테이블)
V20260730_1__vision_drop_behavior.sql     타임스탬프 버전 ← 현재 방식
```

**새 마이그레이션은 타임스탬프 버전으로 만듭니다.**
브랜치를 나눠 작업하면 순차 번호(`V3`, `V4`)가 충돌해 배포가 막히기 때문입니다.

`out-of-order: true` 를 켜서 번호 순서 강제를 해제했고, 대신 세 가지 규칙으로 위험을 막습니다.

```
1. 두 브랜치가 같은 테이블을 동시에 변경하지 않는다
2. 컬럼 추가(확장)는 먼저 배포한다
3. 컬럼 삭제(축소)는 참조가 0건임을 확인한 뒤에 한다
```

> ⚠️ 마이그레이션 파일은 **적용되는 순간 checksum 으로 고정**됩니다. 이후 수정하면 부팅이 실패합니다.
> 잘못 만들었으면 새 파일로 되돌려야 합니다.

### 센서 데이터는 세로형으로 저장

한 메시지가 최대 5행이 됩니다.

```
{ temperature, ph, ammonia, waterLevel{...} }        메시지 1건
        ▼
TEMPERATURE / PH / AMMONIA / WATER_LEVEL / FRESHWATER_LEVEL
        다섯 행이 같은 measured_at 을 공유
```

가로형(한 행에 모든 센서)이 아닌 이유는 **결측 표현** 때문입니다.
하드웨어는 센서 고장 시 값을 `null` 로 보내는데, 가로형에서 이를 `0.0` 으로 채우면
**"수온 0도" 라는 가짜 정상값**이 만들어집니다. 세로형은 **행 자체를 만들지 않아** 결측이 명확합니다.

```java
if (temperature == null) {
    return;   // 센서 고장. 0.0 으로 채우면 안 된다
}
```

### 중복 수신 방어는 DB 제약으로

MQTT QoS 1 은 at-least-once 라 같은 메시지가 두 번 도착합니다.

```sql
UNIQUE KEY uq_reading (tank_id, sensor_type, measured_at)
```

애플리케이션에서 "조회 → 없으면 저장" 하면 **두 동작 사이에 다른 스레드가 끼어듭니다.**
DB 제약에 맡기면 그 틈이 없습니다. 서비스는 발생한 예외를 잡아 넘깁니다.

### MQTT 연결 시점

```java
@EventListener(ApplicationReadyEvent.class)   // @PostConstruct 아님
```

브로커에 `retain=true` 메시지가 있으면 **구독 즉시 메시지가 도착**합니다.
`@PostConstruct` 는 컨텍스트 초기화 중이라 아직 준비되지 않은 빈을 건드릴 수 있습니다.

### 토픽 문자열은 한 곳에서만

```java
MqttTopics.telemetry()   →  "smartfishtank/e205/telemetry"
```

**직접 문자열을 조립하지 마세요.** 브로커는 ACL 에 없는 토픽에 대해
**오류를 반환하지 않고 조용히 버립니다.** 오타가 나면 증상이 "보냈는데 안 옴" 하나뿐이라 추적이 매우 어렵습니다.

### 외부 의존 기능은 게이트를 둡니다

```yaml
fcm.enabled: false    # 키가 없으면 발송기를 끄고 부팅은 성공
```

Firebase 키가 없는 환경(다른 팀원의 로컬, 초기 EC2)에서도 **앱이 떠야** 개발이 막히지 않습니다.

---

## 설정 키

값은 전부 환경변수로 주입되며 기본값이 있습니다.

| 키 | 기본값 | 용도 |
|---|---|---|
| `SPRING_PROFILES_ACTIVE` | `dev` | 프로파일. 운영은 `prod` |
| `DB_HOST` · `DB_PORT` · `DB_NAME` | `localhost:3306/smartfishtank` | |
| `DB_USERNAME` · `DB_PASSWORD` | `smartfishtank` | |
| `REDIS_HOST` · `REDIS_PORT` | `localhost:6379` | |
| `SERVER_PORT` | `8080` | |
| `JWT_SECRET` | 로컬 개발용 문자열 | **운영에서 반드시 교체** |
| `MQTT_HOST` · `MQTT_PORT` · `MQTT_USERNAME` · `MQTT_PASSWORD` | | |
| `SENSOR_STALE_THRESHOLD_SECONDS` | `60` | 이 시간을 넘긴 값은 `stale=true` |
| `SENSOR_LATEST_LOOKBACK_DAYS` | `7` | 최신값 조회의 파티션 프루닝 하한 |
| `SENSOR_CLOCK_SKEW_TOLERANCE_HOURS` | `12` | ⚠️ 기기 시계 오차 임시 보정. 하드웨어 수정 시 제거 |
| `FCM_CREDENTIALS_PATH` · `FCM_ENABLED` | `false` | |

> ⚠️ **Spring 은 `.env` 를 직접 읽지 않습니다.** IDE 실행 시에는 Run Configuration 에 환경변수를 직접 넣어야 합니다.
> 자세한 내용은 루트 `README.md` 를 보세요.

---

## 프로파일

| | `dev` | `prod` |
|---|---|---|
| `show_sql` | `true` | `false` |
| `com.smartfishtank` 로그 | `DEBUG` | `INFO` |
| `org.hibernate.SQL` | `DEBUG` | (없음) |

**로깅만 다릅니다.** 빈 구성이나 `ddl-auto` 는 동일합니다.

---

## 테스트

```bash
./gradlew test
```

MQTT 왕복 테스트(`MqttPublishTest`)는 **로컬 브로커가 떠 있어야** 통과합니다.
`infra/mosquitto/setup-local-broker.sh` 로 띄우세요.

발행 후 실제로 도착하는지 확인하는 이 왕복 테스트가 **ACL 누락을 사전에 잡아내는 유일한 방법**입니다.

---

## API 문서

앱을 띄운 뒤 `http://localhost:8080/swagger-ui.html`

계약 문서는 [`docs/api-spec/`](../docs/api-spec/) 에 있습니다.

| 문서 | 내용 |
|---|---|
| `endpoint-draft.md` | REST 엔드포인트 전체 명세 |
| `mqtt-topic-contract.md` | MQTT 토픽·QoS·retain·ACL 계약 |
| `interface-alignment.md` | 파트 간 인터페이스 정합 |

> ⚠️ 문서와 코드가 다르면 **코드가 맞습니다.** 문서는 코드보다 빨리 낡습니다.
> 불일치를 발견하면 문서를 고쳐 주세요.
