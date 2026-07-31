# SmartFishTank 백엔드 기술스택 결정서

> Jira: **S15P11E205-22 `[be] 기술 스택 확정`**
> 최종 갱신: 2026-07-22
> 평가 근거: [`tech-stack-evaluation/`](./tech-stack-evaluation/) (5개 모델 교차검증, 전원 ADOPT_WITH_CHANGES)
> 2026-07-22 갱신: 클라이언트 확정 = **React Native(Expo)·Android(Galaxy) 데모**. 실시간을 **SSE(포그라운드)** + **FCM(백그라운드 푸시)** 로 명확화.

> ⚠️ **2026-07-31 정정 — SSE 는 폐기했습니다.**
> 아래 본문의 SSE 관련 서술은 **2026-07-22 시점의 설계 기록**입니다.
> 실제로는 구현하지 않았고, 실시간은 **앱이 MQTT `telemetry` 를 직접 구독**하는 방식으로,
> 알림은 **FCM 푸시**, 명령 결과는 **폴링**으로 대체했습니다.
>
> 이 문서는 확정 스택 + 착수 전 보강(Fix)을 하나씩 해결하며 갱신하는 **살아있는 결정서**다.

---

## 1. 확정 스택 (잠금)

| 항목 | 결정 | 비고 |
|---|---|---|
| 언어 | Java 21 (LTS) | 웹검증: SB2.x EOL·VT 이점 TRUE |
| 프레임워크 | Spring Boot 3.x | |
| 빌드 | Gradle | wrapper 버전락 + libs.versions.toml 권장 |
| 주 DB | MySQL 8 | 시간 여유 시 PostgreSQL+TimescaleDB 고도화(선택) |
| 데이터 접근 | JPA + QueryDSL 단일 | MyBatis 혼용 보류, 고빈도 벌크 Insert만 JdbcTemplate 분리 |
| 스키마 관리 | Flyway | |
| 캐시/상태 | Redis | 최신상태·알림TTL·멱등 (단, 부분장애 격리 보강 예정) |
| 클라이언트(FE) | **React Native (Expo) · Android** | Galaxy 데모. `expo-notifications`=FCM, `react-native-sse`=SSE |
| 실시간(BE→앱, 포그라운드) | **SSE (Server-Sent Events)** | Q2 확정: 단방향 푸시·표준 HTTP 인증·자동재연결. RN은 `react-native-sse` 폴리필(JWT 헤더 가능). 다중 인스턴스 팬아웃은 후순위 |
| **푸시 알림(BE→앱, 백그라운드)** | **FCM (Firebase Cloud Messaging)** | 앱 종료/백그라운드 시 위험알림 전달. Android라 최적. BE에 **Firebase Admin SDK + 토큰등록 API** 추가, high-priority 발송 |
| **기기↔BE 통신** | **MQTT (Mosquitto 브로커)** | **Q3 확정**: 업링크 텔레메트리/이벤트/AI/하트비트 + 다운링크 명령. QoS1·persistent session·멱등키 |
| API | /api/v1 + springdoc-openapi | FE codegen (사용자·프로비저닝용 REST) |
| 인증 | Spring Security + JWT(사용자) / MQTT 브로커 인증+ACL(기기) | WS·기기 인증 보강 |
| 시간 | UTC 통일 | BE-NFR-010 |
| 스케줄 | @Scheduled + ShedLock | 분산락(중복실행 방지) |
| 패키지 | 도메인별 분리 | BE-NFR-008 |
| 테스트 | JUnit5 + Testcontainers | |
| 배포/CI | Docker + docker-compose + GitLab CI | MQTT 브로커(Mosquitto) 컨테이너 추가 |

### 핵심 아키텍처 원칙: 엣지 자율제어 (Edge Autonomy)

**백엔드는 "감독자(supervisory)"이지 "제어 임계 루프"가 아니다.** 생명유지 제어(수온·수위 안전·과수위 긴급정지·급여)는 RPi5 로컬 폐루프로 자율 수행하며 **서버/네트워크 장애와 무관**하게 동작한다.

- 근거: HW-NFR-001(로컬 안전제어), HW-FR-009(과수위 "서버 연결 여부와 관계없이" 정지), HW-NFR-002(재부팅 시 안전 디폴트 OFF), HW-FR-014(로컬 안전전환), 프로젝트 목표 ⑦.
- **BE 측 설계 의무**(제어를 서버에 의존시키지 않기):
  - 디바이스가 설정(setpoint)을 **로컬 캐시**로 보유 → 서버 불통 시 마지막 설정으로 계속 운전 (BE-FR-008).
  - 수동명령(BE-FR-009)은 **best-effort** — 실패해도 디바이스 자율운전 지속, 안전은 디바이스 디폴트가 보장.
  - 서버 장애 시 데이터는 **엣지 로컬 큐(FIX-2)** 버퍼링→재전송, 대시보드·알림만 일시 중단, 어항은 안전 유지.
  - **실시간 채널(SSE)·푸시(FCM)는 순수 시각화·알림용** — 죽어도 제어 무관.
- 실제 자율제어 구현 주체는 엣지(RPi5) 펌웨어(HW 팀). BE는 "의존하게 만들지 않는" 책임.

### 실시간 배포 설계: SSE + 카테고리 이벤트  (확정: 2026-07-21, Q2 / 2026-07-22 RN 반영)

BE→**앱(React Native)** 은 **SSE**(단방향 푸시, 앱 포그라운드). 어항당 스트림 1개 + 카테고리를 **이벤트 타입**으로 구분(센서별로 안 쪼갬).
```
GET /api/v1/tanks/{tankId}/stream     ← JWT 필터 + 어항권한 검사 후 연결
  event: sensors  data: {...}   (센서 전부, envelope에 sensorType)
  event: devices  data: {...}   (장치 상태)
  event: alerts   data: {...}   (알림)
  event: ai       data: {...}   (AI 결과)
```
- **센서별 개별 이벤트 X**(과설계) · **완전 통합 X**(관심사 혼재) → 카테고리 이벤트가 균형점.
- 인증: 스트림 엔드포인트가 HTTP라 **표준 JWT + URL tankId 권한검사**(ChannelInterceptor 불필요). RN은 JWT를 **Authorization 헤더**로 전달(브라우저 EventSource 대비 이점).
- 자동 재연결: `react-native-sse` 내장(FE-NFR-005). (RN엔 브라우저 내장 `EventSource`가 없어 폴리필 사용 — 네이티브 앱이라 HTTP/2 연결수 제한 이슈도 없음)
- envelope 예: `{ "sensorType":"TEMP", "value":25.3, "unit":"C", "status":"NORMAL", "measuredAt":"..." }`
- (참고) 클라이언트→서버는 이 채널이 아니라 **REST**로. 기기 제어는 **MQTT**. 그래서 SSE 단방향으로 충분.
- **앱이 백그라운드/종료면 SSE 연결은 OS가 끊음** → 그때 위험알림은 **FCM**이 담당(아래 참조).

### 백그라운드 알림: FCM (Firebase Cloud Messaging)  (확정: 2026-07-22)

모바일 앱은 **백그라운드/종료 시 OS가 네트워크 연결(SSE·WS·MQTT 전부)을 끊는다.** 즉 앱이 꺼지면 SSE로는 위험알림을 못 준다 → **FCM 푸시가 필수**(SSE로 대체 불가).

- **역할 분담**: 앱 **포그라운드** = SSE 실시간 스트림 / 앱 **백그라운드·종료** = FCM 푸시 알림.
- **대상**: 위험 알림(BE-FR-010) 등 놓치면 안 되는 이벤트. 일반 센서 스트림은 FCM 안 씀(포그라운드 SSE로 충분).
- **BE 추가 작업**:
  - `Firebase Admin SDK` 의존성 + 서비스계정 키로 서버에서 발송.
  - **디바이스 토큰 등록 API**: `POST /api/v1/devices/push-token` (앱이 FCM 토큰을 BE에 등록, 사용자·어항 매핑).
  - 알림 생성 시 분기: 대상 사용자 앱이 SSE 연결 중이면 SSE, 아니면 FCM 발송(또는 병행).
- **Android(Galaxy) 주의**: 삼성 배터리 최적화가 백그라운드를 공격적으로 죽임 → **high-priority 메시지**로 발송(Doze에서도 깨움), 데모 폰은 앱을 배터리 **"제한 없음"** 예외 처리.
- **FE**: Expo `expo-notifications`(Android에서 내부적으로 FCM). 실제 푸시 수신은 **dev build(EAS)** 필요.

### 기기↔BE 통신: MQTT  (Q3 확정: 2026-07-21)

REST 대신 **MQTT** 채택. 이유: 다운링크(서버→기기 제어, BE-FR-009)를 NAT 뒤 기기에 즉시 push 가능 + QoS·오프라인 버퍼링을 프로토콜이 제공. 브로커는 **Mosquitto**(경량; 대규모면 EMQX).

**계층 그림:**
```
기기 ↔ BE       : MQTT (업링크 텔레메트리·이벤트·AI·하트비트 / 다운링크 명령)
BE → 브라우저   : SSE 카테고리 이벤트 (위 참조)
BE ↔ BE(다중)   : Redis pub/sub relay (후순위)
```

**MQTT 토픽 (센서별로 쪼개지 않고 통합):**
```
# 업링크 (기기 publish, BE는 와일드카드 smartfishtank/+/... 구독)
smartfishtank/{tankId}/telemetry   ← 주기 센서 배치(10초, 전 센서 스냅샷)
smartfishtank/{tankId}/event       ← 이상 이벤트 즉시(임계초과·센서오류·수위)
smartfishtank/{tankId}/ai          ← AI 결과
smartfishtank/{tankId}/status      ← 장치 상태
smartfishtank/{tankId}/heartbeat   ← 하트비트
# 다운링크 (BE publish, 기기는 자기 것만 구독)
smartfishtank/{tankId}/cmd         ← 수동명령·설정 push
```
- **센서별 개별 토픽 X** — 배치 스냅샷이 효율·일관적, 최신값은 BE 캐시가 관리. (단 MQTT는 와일드카드·retained로 센서별도 가능은 함)
- **보고 모델**: 정상=주기 telemetry(QoS1) + 이상=event 즉시. 감지 주기(로컬)와 보고 주기 분리.
- **QoS/세션**: telemetry·event·cmd = QoS1(at-least-once), persistent session → 기기/서버 단절 시 브로커가 보관·재전송. **Last Will**로 기기 비정상 종료 통지(하트비트 보완).

### 미디어/스냅샷 저장: 로컬 파일시스템 + 추상화  (Q5 확정: 2026-07-21)

- **저장 대상**: 원본 영상 X(AI-NFR-010). 이상/탐지 순간 **증거 스냅샷 JPEG**만(월 ~100MB). 사용자 확인용(FE-FR-014).
- **초기 구현체**: **로컬 파일시스템** `/data/snapshots/{tankId}/{date}/{id}.jpg` + DB에 경로 메타.
- **공통(구현 무관)**: `SnapshotStore` **인터페이스로 추상화**(→ 나중에 MinIO/S3 싸게 교체) + **보존 라이프사이클**(N일 후 자동삭제, 스케줄 잡, AI-NFR-010).
- **업로드 경로**: 이미지는 **MQTT 아님**(크기). Jetson이 **REST multipart 업로드**(또는 presigned URL 직업로드). → 텔레메트리=MQTT, 미디어=REST 분리.

### 라이브 영상 시청 (카메라 스트림): 데모 범위  (확정: 2026-07-21)

- 요구사항 명세엔 명시 없음 — **데모용 부가 기능**(상용 아님). 카메라 = **Jetson**.
- 영상은 **Spring BE 우회**: 프론트가 **Jetson 스트림(웹 링크)에 직접 연결**. 영상 바이트는 BE가 안 나름.
- **BE 역할 = 접근 인가만**: 인증 사용자에게 어항 권한(BE-FR-020) 확인 후 **스트림 URL 제공**(공개 하드코딩 링크 지양). 그 이상 안 함.
- **데모 전제 = 같은 네트워크.** 원격 회원 접속·상용은 **후순위**(미디어서버 MediaMTX 중계 + 서명 URL + HTTPS 필요).
- 주의: Jetson CV+스트리밍 동시 부하 확인(AI-NFR-007). 텔레메트리 스택(MQTT/SSE/REST)과 **분리**.

---

## 2. 해결된 보강 (Fixes)

### ✅ FIX-1. 시계열 저장 — 파티셔닝 + 보존 + 집계  (해결: 2026-07-21)

**문제(F1, 5/5 만장일치·웹검증 TRUE):** MySQL 단일 시계열에 파티셔닝/보존정책 부재 → 무한 누적 시 범위조회 풀스캔·인덱스 팽창, 오래된 데이터 삭제(DELETE)도 느림.

**결정:**
- 파티션 단위: **월별 RANGE**
- 원본 보존: **3개월** 후 `DROP PARTITION`
- 집계: **1분 + 1시간** (avg·min·max·count) — 1분 ~1년, 1시간 장기 보존
- 근거: 해수어항 수질은 완만 변화 → 고빈도 원본은 단기, 장기 추세는 시간단위로 충분. min/max 보존으로 온도급변·암모니아 스파이크 등 위험 이벤트 포착.

**① 원본 테이블 (필수 복합인덱스 + 월별 파티션):**
```sql
CREATE TABLE sensor_reading (
    id          BIGINT        NOT NULL AUTO_INCREMENT,
    tank_id     BIGINT        NOT NULL,
    sensor_type VARCHAR(20)   NOT NULL,
    value       DECIMAL(10,4) NOT NULL,
    unit        VARCHAR(10)   NOT NULL,
    status      VARCHAR(20)   NOT NULL,
    measured_at DATETIME(3)   NOT NULL,
    received_at DATETIME(3)   NOT NULL,
    PRIMARY KEY (id, measured_at),                       -- 파티션 키 포함(MySQL 규칙)
    KEY idx_query (tank_id, sensor_type, measured_at)    -- 범위조회 복합인덱스(필수)
)
PARTITION BY RANGE COLUMNS (measured_at) (
    PARTITION p2026_07 VALUES LESS THAN ('2026-08-01'),
    PARTITION p2026_08 VALUES LESS THAN ('2026-09-01'),
    PARTITION p2026_09 VALUES LESS THAN ('2026-10-01'),
    PARTITION pmax     VALUES LESS THAN (MAXVALUE)
);
```

**② 집계 테이블 (장기 그래프용, BE-NFR-005 원본·집계 분리):**
```sql
CREATE TABLE sensor_reading_1m (
    tank_id BIGINT NOT NULL, sensor_type VARCHAR(20) NOT NULL,
    bucket_start DATETIME NOT NULL,
    avg_value DECIMAL(10,4), min_value DECIMAL(10,4), max_value DECIMAL(10,4), sample_count INT,
    PRIMARY KEY (tank_id, sensor_type, bucket_start)
);
CREATE TABLE sensor_reading_1h (
    tank_id BIGINT NOT NULL, sensor_type VARCHAR(20) NOT NULL,
    bucket_start DATETIME NOT NULL,
    avg_value DECIMAL(10,4), min_value DECIMAL(10,4), max_value DECIMAL(10,4), sample_count INT,
    PRIMARY KEY (tank_id, sensor_type, bucket_start)
);
```

**③ 조회 라우팅 (그래프 기간별):**
| 기간 | 소스 |
|---|---|
| 1h | 원본(raw) |
| 24h | 1분 집계 |
| 7d | 1시간 집계 |
| 30d | 1시간 집계 |

**④ 보존·유지보수 (월 1회 `@Scheduled + ShedLock` 잡):**
```sql
-- 다음 달 파티션 미리 추가
ALTER TABLE sensor_reading REORGANIZE PARTITION pmax INTO (
    PARTITION p2026_10 VALUES LESS THAN ('2026-11-01'),
    PARTITION pmax     VALUES LESS THAN (MAXVALUE)
);
-- 3개월 지난 원본 파티션 즉시 삭제(DELETE 대비 압도적으로 빠름)
ALTER TABLE sensor_reading DROP PARTITION p2026_07;
```
- 집계 롤업(1분·1시간)도 같은 스케줄 잡에서 갱신.

**⑤ Flyway 반영:** 초기 파티션 테이블·집계 테이블 생성은 `V__` 마이그레이션. 굴러가는 파티션 추가/DROP은 런타임 스케줄 잡 담당(날짜 의존이라 마이그레이션 부적합).

### ✅ FIX-2. 엣지(RPi5/Jetson) 수신 인증  (해결: 2026-07-21)

**문제(F3, 다수 지적):** 사용자 JWT를 디바이스에 재사용 = 결함. JWT는 사람용(만료·리프레시)이라 토큰 만료 시 센서수신·하트비트 마비, 자격증명 유출 시 계정 전체 위험, 어항별 권한(BE-FR-020) 검증 부재.

**결정:**
- **인증 방식: per-device API Key** (HTTPS 전송, 서버는 해시 저장, 어항 스코프·로테이션·폐기 지원). mTLS는 **후속 강화 경로**로만 명시(1~2대에 PKI 과함). 리플레이 방어 필요 시 HMAC 서명 후속 추가.
- **멱등키: 자연 복합키 UNIQUE** — 재전송 중복을 DB가 최종 차단, Redis 빠른 dedup이 1차.

**① 디바이스 레지스트리 테이블:**
```sql
CREATE TABLE device (
    device_id    BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    tank_id      BIGINT       NOT NULL,
    device_type  VARCHAR(20)  NOT NULL,          -- RPI5 | JETSON
    api_key_hash VARCHAR(255) NOT NULL,          -- 원문 아님, 해시만 저장
    status       VARCHAR(20)  NOT NULL,          -- ACTIVE | REVOKED
    last_seen_at DATETIME(3),
    created_at   DATETIME(3)  NOT NULL,
    KEY idx_tank (tank_id)
);
```

**② 멱등 UNIQUE (파티셔닝 호환 — 파티션키 measured_at 포함):**
```sql
ALTER TABLE sensor_reading
  ADD UNIQUE KEY uq_reading (tank_id, sensor_type, measured_at);
-- INSERT ... ON DUPLICATE KEY IGNORE 로 재전송 중복 흡수. (BE-FR-018 / BE-NFR-004)
-- 2단 방어: Redis 빠른 dedup(1차) + DB 유니크(최종 진실).
```

**③ Spring Security 필터 체인 분리:**
```
/api/v1/ingest/**, /api/v1/devices/heartbeat  → [디바이스 API Key 필터] (세션X)
/api/v1/** (나머지)                            → [사용자 JWT 필터]
```
- 다중 `SecurityFilterChain`으로 디바이스/사용자 경로 분리.
- 키 검증 → 디바이스 조회 → **payload.tank_id == device.tank_id 검증**(BE-FR-020).

**④ 부가:**
- **레이트리밋**(디바이스별): 오작동/탈취 디바이스의 폭주 방지(BE-NFR-001 보호).
- **엣지 로컬 큐**(디바이스 측, SQLite/WAL + 지수 백오프): 오프라인 버퍼링 후 재전송 → BE 멱등키와 짝. *엣지 코드 몫이나 BE 계약이 의존하므로 명시.*

**⑤ MQTT 전환 반영 (Q3 확정에 따른 갱신):**
- 인증 위치가 HTTP → **MQTT 브로커**로 이동: 디바이스별 **MQTT 자격증명(username/password 또는 클라이언트 인증서)** + **토픽 ACL**로 "디바이스는 자기 어항 토픽만 pub/sub"을 **브로커 레벨에서** 강제(BE-FR-020). 위 ③ HTTP 필터체인은 **사용자/프로비저닝 REST에만** 적용.
- 디바이스 API Key(①)는 프로비저닝·MQTT 자격증명 발급 근거로 유지. 멱등키(②)는 BE 저장단에 그대로.
- 오프라인 버퍼링은 **MQTT QoS1+persistent session이 1차 담당**, 엣지 로컬 큐는 브로커 자체 불통 시 보조.

### ✅ FIX-3. 실시간 채널 구독 인증  (해결: 2026-07-21, Q2=SSE 반영)

**문제(F4, 다수 지적):** 실시간 채널에서 어항 권한을 검증 안 하면, 아무나 타인 어항의 실시간 스트림을 받아볼 수 있음(BE-FR-020 위반).

**결정 (SSE 기준):**
- 실시간 채널이 **SSE(HTTP)** 라 **표준 Spring Security JWT 필터**가 그대로 적용됨.
- 스트림 엔드포인트 `GET /api/v1/tanks/{tankId}/stream`에서 **URL의 tankId로 어항 권한(BE-FR-020) 검사** → 미인가면 403. (별도 ChannelInterceptor 불필요 = STOMP 대비 단순)
- **토큰 만료**: 연결 시 검증 + 재연결 시 재인증(EventSource 자동재연결로 새 토큰).

```java
@GetMapping(value="/api/v1/tanks/{tankId}/stream", produces=MediaType.TEXT_EVENT_STREAM_VALUE)
public SseEmitter stream(@PathVariable Long tankId, @AuthenticationPrincipal User user) {
    if (!tankPermission.canRead(user, tankId))       // 어항 권한검사(BE-FR-020)
        throw new AccessDeniedException("타인 어항 스트림 차단");
    return sseRegistry.register(tankId, user);        // 이후 sensors/alerts/ai/devices 이벤트 push
}
```

> 참고: 향후 브라우저 채널에 양방향이 필요해져 STOMP로 전환하면, CONNECT에서 JWT·SUBSCRIBE에서 어항권한을 `ChannelInterceptor`로 검증하는 방식으로 대체(원리 동일).

### ✅ FIX-4. 부분장애 격리 (BE-NFR-001)  (해결: 2026-07-21)

**문제(F6, 5/5 만장일치):** ① Redis 단일 장애점(최신상태+알림중복+fan-out 몰빵 → 죽으면 실시간 마비+알림 폭주) ② DB/수신 부하가 조회 API로 전이.

**결정:**

**① 2단 캐시 (Caffeine L1 → Redis L2)** — 최신상태(BE-FR-004)
```
조회: Caffeine(로컬, ~µs, TTL 수초) → miss → Redis(L2) → miss → DB
      ↑ Redis 죽어도 수초 전 데이터로 대시보드 생존
```

**② 알림 중복방지 폴백** — DB `last_alert_at`을 최종 진실로
```
Redis TTL(SET NX) = 빠른 경로, Redis 장애 시 DB last_alert_at 비교로 폴백
→ Redis 없이도 알림 폭주 방지 (BE-FR-012 보장)
```

**③ 장애 전이 차단 — Resilience4j** (Spring Boot 3 표준)
- **timeout**: 모든 외부 호출(DB·Redis·AI서버·장치명령)에 타임아웃.
- **circuit breaker**: 불안정 외부(AI서버·장치)는 반복 실패 시 서킷 open → 빠른 실패 + 폴백.
- **bulkhead**: 수신/조회 자원 분리로 한쪽 폭주가 다른 쪽을 굶기지 않음.
```java
@CircuitBreaker(name="aiServer", fallbackMethod="aiUnavailable")
@TimeLimiter(name="aiServer")
public CompletableFuture<AiResult> callAi(...) { ... }   // AI 죽어도 백엔드 전체는 정상
```

**④ 수신(ingestion) 격리 — MQTT 반영**
- 수신은 MQTT 브로커가 앞단 완충: **QoS1 + persistent session**이 BE 일시 장애 시 메시지를 보관·재전송 → 조회 API와 자연 격리.
- BE는 브로커 구독→DB 저장을 **bulkhead**로 격리(수신 폭주가 조회 자원 잠식 방지). 별도 메시지큐(Kafka)는 미도입 = YAGNI(브로커가 완충 역할).

### ✅ FIX-5. 백업·복구 (BE-NFR-007)  (해결: 2026-07-21)

**문제(F7):** Flyway를 복구책으로 오인. Flyway는 **스키마 버전 관리**일 뿐 데이터 백업이 아님 → DB 유실 시 데이터 복구 불가.

**결정: mysqldump + binlog PITR (RPO~0)**

**① MySQL 백업 — 2단**
```bash
# ① 야간 논리 백업 (mysqldump), DB 호스트 "밖"에 저장
mysqldump --single-transaction --routines --triggers smartfishtank | gzip > backup_$(date).sql.gz
# ② binlog 켜서 PITR 여지 (my.cnf: log_bin=ON, binlog_expire_logs_seconds=604800(7일))
```
- 파티셔닝(FIX-1) 3개월 보존이라 덤프 크기 bounded.

**② Redis — 경량/생략:** 캐시라 유실돼도 DB에서 워밍업. RDB 스냅샷 가볍게(또는 생략), AOF 불필요.

**③ 복구 절차 (BE-NFR-007 핵심 산출물):**
```
1) 새 MySQL 프로비저닝  2) Flyway 실행(스키마 복원)
3) mysqldump 적재(데이터 복원)  4) (PITR) binlog 재생 → 장애 직전 시점
5) 앱 재시작 → Redis는 DB에서 자동 워밍업
```
→ **Flyway(구조) + 덤프(데이터) 상호보완.** "Flyway는 백업 아니다"의 완성.

**④ 운영 원칙:** 백업은 DB 호스트 밖 저장 · 보존 일7+주4 롤링 · **복원 테스트 주기 수행**(BE-NFR-007) · 자동화는 `@Scheduled + ShedLock` 야간 잡(파티션 유지보수와 함께).

### ✅ FIX-6. 관찰가능성 (BE-NFR-009)  (해결: 2026-07-21)

**문제:** Micrometer(메트릭) 단독 → 분산 추적 부재. 엣지(MQTT)→BE→DB/Redis→SSE(+AI호출) 흐름에서 어디서 지연·실패했는지 못 꿴다.

**결정: 기본 스택 확정 (풀스택은 후순위)**

**① 3기둥**
- **로그**: Logback JSON + **MDC** (correlationId/traceId 박기)
- **메트릭**: Micrometer + Actuator
- **추적**: **Micrometer Tracing** (traceId/spanId 자동 생성·전파) ← 핵심 추가

**② correlationId/traceId 전파**
```
엣지 MQTT 메시지에 correlationId 포함(또는 BE 수신 시 생성)
 → BE: MDC.put("cid", ...) → 이 흐름 모든 로그에 자동 박힘
 → AI 서버 호출 시 헤더 전파 → SSE 이벤트에도 포함
→ 장애 시 cid 하나로 [엣지~BE~AI] 로그를 한 줄로 꿴다
```

**③ 핵심 메트릭·헬스**
- 메트릭: MQTT 수신량/실패, DB 쿼리지연, **캐시 적중률**, 알림 생성수, **SSE 연결수**, **Resilience4j 서킷 상태**(FIX-4).
- 헬스: Actuator `/health`에 **DB·Redis·MQTT 브로커** indicator (liveness/readiness).

**④ 후순위**: Prometheus + Grafana + 트레이스 백엔드(Zipkin/Tempo). 기본 스택의 traceId는 로그 grep으로 추적 가능하므로 NFR-009 충족. 시각 대시보드 필요시 도입.

### ✅ FIX-7. 누락 도메인/로직  (해결: 2026-07-21)

**문제:** 초안에서 매핑이 비었던 요구사항 5개를 표준 방식으로 채움.

**① 합사정보 (BE-FR-019)**
- 레퍼런스 테이블 `marine_species`(어종·최소수조·수온/pH/염도 범위·공격성·주의사항) + 조건기반 합사 점수 서비스.
- `GET /tanks/{id}/cohabitation?species=X` → 위험점수 + 근거. 시드는 Flyway.

**② 서버측 이상치 탐지 (BE-FR-021)**
- 수신 시 룰 엔진: 임계값 이탈(설정 범위) + 이동평균 Z-score(스파이크) + 급변율 → 위반 시 알림 생성(BE-FR-010).
- 엣지 안전 임계(로컬 즉시)와 별개의 "분석·설정기반·교차센서" 레이어. 무거운 CEP 미도입(YAGNI).

**③ 알림 상태머신 (BE-FR-011)**
- status enum OPEN→ACKNOWLEDGED→RESOLVED, 전이 검증(역전이 금지), 조건 해소 시 자동 RESOLVED.
- Spring StateMachine 미사용 → 서비스단 enum 가드로 단순 구현(YAGNI).

**④ 감사/추적성 (BE-NFR-006)**
- JPA Auditing(`@CreatedDate/@LastModifiedDate/@CreatedBy/@LastModifiedBy` + `AuditorAware`로 SecurityContext 사용자).
- 민감 액션(수동제어 BE-FR-009·설정변경 BE-FR-008·알림확인) 전용 `audit_log` 테이블(누가/무엇/언제/before-after).

**⑤ 멱등키 (BE-NFR-004)**
- FIX-2 자연복합키로 센서 해결. 이벤트/AI결과는 자연키 또는 디바이스 event_id UNIQUE로 확장.

---

## 3. 미해결 보강 (Pending Fixes)

- ~~전부 해결됨.~~ **FIX-1 ~ FIX-7 모두 완료 (2026-07-21).** 착수 전 필수 3조건 포함 전 항목 반영. — 합사정보(FR-019), 서버 이상치 룰엔진(FR-021), 알림 상태머신(FR-011), JPA Auditing(NFR-006), 멱등키 구체전략(NFR-004).

## 4. 미결 결정 (Open Decisions — 사용자 확정 필요)

- [x] **Q2 실시간:** ~~SSE vs STOMP~~ → **SSE 확정** (2026-07-21, MQTT가 기기제어를 가져가 브라우저 채널이 순수 단방향). 위 "실시간 배포 설계: SSE" 참조
- [x] **Q3 엣지 통신:** ~~REST vs MQTT~~ → **MQTT 확정** (2026-07-21, 위 "기기↔BE 통신: MQTT" 참조)
- [x] **Q5 미디어 구현체:** ~~로컬 vs MinIO~~ → **로컬 파일시스템 확정** (2026-07-21, SnapshotStore 추상화·보존정책 공통). 위 "미디어/스냅샷 저장" 참조
- [x] **Q7 클라이언트/실시간 조합:** → **React Native(Expo)·Android(Galaxy) + SSE(포그라운드) + FCM(백그라운드)** 확정 (2026-07-22). 브라우저 전제였던 EventSource·HTTP/2 근거를 RN 폴리필·FCM 기준으로 정정. 위 "실시간 배포 설계 / 백그라운드 알림: FCM" 참조
