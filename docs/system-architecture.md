# SmartFishTank 시스템 아키텍처 — 입력·출력·연결

> Jira: **S15P11E205-22 / S15P11E205-5(아키텍처 설계)**
> 최종 갱신: 2026-07-22 (클라이언트=React Native·Android, 실시간=SSE 포그라운드 + FCM 백그라운드 반영)

> ⚠️ **2026-07-31 정정 — SSE 는 폐기했습니다.**
> 아래 본문의 SSE 관련 서술은 **2026-07-22 시점의 설계 기록**입니다.
> 실제로는 구현하지 않았고, 실시간은 **앱이 MQTT `telemetry` 를 직접 구독**하는 방식으로,
> 알림은 **FCM 푸시**, 명령 결과는 **폴링**으로 대체했습니다.
> 근거: [`tech-stack-decision.md`](./tech-stack-decision.md) · [`SmartFishTank_요구사항_명세서.md`](./SmartFishTank_요구사항_명세서.md)
>
> 확정된 기술스택 기준으로 "무엇이 들어오고(input), 무엇이 나가고(output), 컴포넌트가 어떻게 연결되는지"를 정리한다.

---

## 1. 전체 컴포넌트 연결도

```mermaid
flowchart LR
    subgraph Edge["엣지 (현장)"]
      RPI["RPi5<br/>센서 수집·로컬 안전제어·액추에이터"]
      JET["Jetson Orin Nano<br/>카메라·CV(탐지·활동량)"]
    end

    BROKER[("MQTT Broker<br/>Mosquitto")]

    subgraph Server["백엔드 (Spring Boot)"]
      BE["BE 애플리케이션"]
      CAF["Caffeine L1 캐시"]
      BE --- CAF
    end

    MYSQL[("MySQL 8<br/>파티션+집계+도메인")]
    REDIS[("Redis L2<br/>캐시·dedup")]
    FS["로컬 FS<br/>스냅샷"]

    FE["React Native 앱<br/>(Android/Galaxy)"]
    FCM["FCM<br/>Google 푸시"]

    RPI -- "telemetry·event·status·heartbeat (MQTT ↑)" --> BROKER
    JET -- "ai·heartbeat (MQTT ↑)" --> BROKER
    BROKER --> BE
    BE -- "cmd (MQTT ↓)" --> BROKER
    BROKER -- "cmd" --> RPI

    JET -- "증거 스냅샷 (REST 업로드)" --> BE

    BE <--> MYSQL
    BE <--> REDIS
    BE --> FS

    FE -- "명령·설정·이력·인증 (REST)" --> BE
    BE -- "실시간 이벤트 (SSE ↓, 포그라운드)" --> FE
    BE -- "위험알림 (FCM ↓, 백그라운드)" --> FCM
    FCM -. "앱 꺼져도 알림" .-> FE
    JET -. "라이브 영상 (직접 연결, BE는 인가 URL만)" .-> FE
```

---

## 2. 입력 (Inputs) — 시스템으로 무엇이 들어오나

| 출처 | 입력 데이터 | 프로토콜 | 진입점 | 요구사항 |
|---|---|---|---|---|
| **RPi5** | 센서 배치(수온·pH·암모니아·수위 등, 10초) | MQTT | `smartfishtank/{tankId}/telemetry` | BE-FR-002/003 |
| **RPi5** | 이상 이벤트(임계초과·센서오류·수위) 즉시 | MQTT | `.../event` | BE-FR-010/013 |
| **RPi5** | 장치 상태(히터/팬/펌프/급여기 ON·OFF) | MQTT | `.../status` | BE-FR-005 |
| **RPi5/Jetson** | 하트비트(온라인 상태) | MQTT | `.../heartbeat` | BE-FR-017 |
| **Jetson** | AI 결과(탐지·활동량·먹이반응·이상행동·모델버전) | MQTT | `.../ai` | BE-FR-015 |
| **Jetson** | 증거 스냅샷 이미지(JPEG) | REST(multipart) | `POST /api/v1/ingest/snapshots` | AI-NFR-010 |
| **사용자(FE)** | 로그인·설정변경·수동명령·급여일정·염도입력·합사조회 | REST | `/api/v1/...` | BE-FR-001/008/009/013/014/019 |
| **사용자(FE)** | 실시간 구독 연결(앱 포그라운드) | SSE(HTTP GET) | `GET /api/v1/tanks/{id}/stream` | BE-FR-006 |
| **사용자(FE)** | FCM 푸시 토큰 등록 | REST | `POST /api/v1/devices/push-token` | BE-FR-010 |

## 3. 출력 (Outputs) — 시스템이 무엇을 내보내나

| 수신자 | 출력 데이터 | 프로토콜 | 경로 | 요구사항 |
|---|---|---|---|---|
| **RPi5** | 수동명령·설정 push(팬 정지, 목표수온 등) | MQTT | `smartfishtank/{tankId}/cmd` | BE-FR-008/009 |
| **앱(FE) 포그라운드** | 실시간 이벤트(sensors·alerts·ai·devices) | SSE | 스트림 이벤트 | BE-FR-006 |
| **앱(FE) 백그라운드/종료** | 위험 알림 푸시 | **FCM** | 디바이스 푸시토큰 | BE-FR-010 |
| **앱(FE)** | 이력·그래프·최신상태·설정·합사정보 | REST/JSON | `/api/v1/...` | BE-FR-004/007/016/019 |
| **앱(FE)** | 증거 스냅샷 이미지 | REST(파일/경로) | `/api/v1/.../snapshots/...` | FE-FR-014 |
| **앱(FE)** | 위험 알림(현재값·기준값·조치) | SSE(포그라운드) + FCM(백그라운드) + REST(목록) | alerts | BE-FR-010/011, FE-FR-007/008 |
| **앱 ← Jetson** | 라이브 영상(BE 우회 직접) | 직접 스트림 | Jetson 스트림 URL | (데모) |

## 4. 핵심 데이터 흐름

### 4-1. 센서 텔레메트리 → 대시보드 (메인 경로)

```mermaid
sequenceDiagram
    participant RPI as RPi5
    participant BRK as MQTT Broker
    participant BE as Spring BE
    participant DB as MySQL
    participant CACHE as Caffeine/Redis
    participant FE as 앱(RN)
    participant FCM as FCM

    RPI->>BRK: telemetry (10초 배치, QoS1)
    BRK->>BE: 구독 전달
    BE->>DB: 저장 (고빈도는 JdbcTemplate 벌크)
    BE->>CACHE: 최신상태 갱신 (L1→L2)
    BE->>BE: 서버측 이상치 룰(BE-FR-021)
    alt 이상 감지
        BE->>DB: 알림 생성 (dedup: Redis TTL + DB last_alert_at)
        BE-->>FE: SSE event: alerts (앱 포그라운드)
        BE->>FCM: 위험알림 push (앱 백그라운드/종료)
        FCM-->>FE: OS 푸시 알림
    end
    BE-->>FE: SSE event: sensors
```

### 4-2. 사용자 수동명령 → 기기 (+ 엣지 자율제어)

```mermaid
sequenceDiagram
    participant FE as 앱(RN)
    participant BE as Spring BE
    participant BRK as MQTT Broker
    participant RPI as RPi5

    FE->>BE: REST 수동명령 (JWT)
    BE->>BE: 인증·어항권한(BE-FR-020)·안전검증·감사로그(BE-NFR-006)
    BE->>BRK: cmd 발행 (MQTT, best-effort)
    BRK->>RPI: cmd 전달
    Note over RPI: 서버 불통이어도 RPi5는<br/>로컬 안전제어 자율 지속(엣지 자율제어)
    RPI-->>BRK: status (결과 회신)
    BRK-->>BE: status → 저장·SSE devices
```

### 4-3. 그래프 이력 조회

```mermaid
sequenceDiagram
    participant FE as 앱(RN)
    participant BE as Spring BE
    participant DB as MySQL
    FE->>BE: GET 이력 (기간 1h/24h/7d/30d)
    BE->>DB: 기간별 소스 선택(1h=원본, 24h=1분집계, 7d·30d=1시간집계)
    DB-->>BE: 시계열 데이터(QueryDSL)
    BE-->>FE: JSON
```

### 4-4. AI 결과 / 스냅샷

```mermaid
sequenceDiagram
    participant JET as Jetson
    participant BRK as MQTT Broker
    participant BE as Spring BE
    participant DB as MySQL
    participant FS as 로컬 FS
    participant FE as 앱(RN)

    JET->>BRK: ai 결과 (MQTT)
    BRK->>BE: 전달
    BE->>DB: AI 결과 저장(BE-FR-015)
    BE-->>FE: SSE event: ai
    JET->>BE: 증거 스냅샷 (REST 업로드)
    BE->>FS: 파일 저장 (SnapshotStore)
    BE->>DB: 경로 메타 저장 (+보존정책 N일)
```

### 4-5. 라이브 영상 (데모)

```mermaid
sequenceDiagram
    participant FE as 앱(RN)
    participant BE as Spring BE
    participant JET as Jetson
    FE->>BE: GET 카메라 스트림 요청(JWT)
    BE->>BE: 어항 권한 확인(BE-FR-020)
    BE-->>FE: 스트림 URL 발급(공개 하드코딩 X)
    FE->>JET: 스트림에 직접 연결 (영상 바이트 BE 우회)
    Note over FE,JET: 데모=같은 네트워크. 원격/상용은<br/>미디어서버 중계+서명URL 후순위
```

---

## 5. 컴포넌트 ↔ 저장소 연결 매핑

| BE 내부 연결 | 방식 | 용도 |
|---|---|---|
| BE ↔ MySQL | JPA/QueryDSL(도메인·조회), JdbcTemplate(고빈도 벌크 Insert) | 영속 저장 |
| BE ↔ Redis(L2) | Spring Data Redis | 최신상태 캐시·알림 dedup TTL |
| BE ↔ Caffeine(L1) | 로컬 인메모리 | 최신상태 1차 캐시(Redis 장애 생존) |
| BE ↔ 로컬 FS | SnapshotStore 인터페이스 | 증거 스냅샷(→ 후에 MinIO 교체 가능) |
| BE ↔ MQTT Broker | MQTT 클라이언트(구독+발행) | 기기 통신 |

## 6. 프로토콜 요약 (왜 각각)

| 링크 | 프로토콜 | 이유 |
|---|---|---|
| 기기 → BE | **MQTT** | 저빈도 텔레메트리 + 다운링크 push + QoS/오프라인버퍼 |
| BE → 앱(포그라운드) | **SSE** | 순수 단방향 실시간 푸시, 표준 HTTP 인증, 자동재연결(RN=`react-native-sse`) |
| BE → 앱(백그라운드) | **FCM** | 앱 종료/백그라운드 시 위험알림 푸시(SSE로 대체 불가) |
| 사용자 → BE | **REST** | 요청-응답(명령·설정·이력·인증·푸시토큰 등록) |
| 스냅샷 업로드 | **REST(multipart)** | 이미지는 MQTT 부적합(크기) |
| 라이브 영상 | **직접 연결** | 고대역폭 영상은 BE 우회, BE는 인가만 |

## 7. 경계 원칙 (한 줄 요약)

- **제어 임계 루프는 엣지(RPi5) 자율** — BE는 감독자, 죽어도 어항 안전 유지.
- **BE는 영상 바이트를 나르지 않는다** — 스냅샷은 저장만, 라이브는 인가만.
- **실시간은 시각화 편의** — 놓친 데이터는 REST + 최신상태 캐시로 복구.

---

## 8. 기술·용어 상세 설명 (학습용)

> 우리 스택에 나오는 통신 방식·인프라 용어를 처음 보는 사람도 이해하도록 비유와 함께 정리한다.

### 8-0. 먼저 — 통신 방식 3가지 큰 그림

우리는 상황마다 다른 통신 방식을 씁니다. 뿌리부터 구분하면:

| 방식 | 한 줄 | 비유 |
|---|---|---|
| **요청-응답 (REST)** | 클라이언트가 물으면 서버가 답함 | 도서관에서 책 **빌리러 감**(필요할 때 감) |
| **발행-구독 (Pub/Sub)** | 토픽에 발행하면 구독자에게 자동 배달 | **라디오 방송**(주파수 맞추면 알아서 들림) |
| **스트리밍** | 데이터가 계속 흐름 | **생중계 영상** |

→ REST=사용자 명령/조회, Pub/Sub=MQTT·SSE(실시간), 스트리밍=라이브 영상, **FCM=앱 백그라운드 푸시 알림**.

### 8-1. REST API

- **무엇**: HTTP로 요청하고 응답받는 방식. `GET`(조회)·`POST`(생성)·`PUT`(수정)·`DELETE`(삭제).
- **특징**: **무상태(stateless)** — 요청할 때만 연결, 서버가 클라이언트를 계속 기억 안 함. 그래서 서버 늘리기(확장) 쉬움.
- **우리 용도**: 사용자의 명령·설정·이력 조회, 스냅샷 업로드.

### 8-2. Pub/Sub & 브로커 (개념)

- **Pub/Sub(발행-구독)**: **발행자**가 "토픽"에 메시지를 던지면, 그 토픽을 **구독**한 쪽이 자동으로 받음. 발행자와 구독자는 **서로를 몰라도 됨**(느슨한 결합).
- **브로커(Broker)**: 발행자와 구독자 사이의 **중개 우체국**. 메시지를 받아 구독자들에게 배달.
- **비유**: 방송국이 주파수(토픽)로 송출(발행) → 라디오(구독)가 수신. **방송국 = 브로커**.

### 8-3. MQTT ⭐ (기기↔BE)

- **무엇**: **IoT 기기용 경량 Pub/Sub 프로토콜**. 브로커를 통해 기기와 서버가 메시지를 주고받음.
- **왜 IoT에 좋나**: 헤더가 작아 **가볍고**, 연결을 **유지**해서 서버가 기기로 **먼저 push** 가능, 불안정한 네트워크에 강함.
- **토픽(Topic)**: 계층형 문자열. 예 `smartfishtank/1/telemetry`. 구독 시 **와일드카드** 사용:
  - `+` = 한 단계 (`smartfishtank/+/telemetry` = 모든 어항의 telemetry)
  - `#` = 여러 단계 (`smartfishtank/1/#` = 1번 어항의 전부)
- **QoS (전송 보장 수준)**:
  - `0` 최대 한 번 (유실 가능, fire & forget)
  - `1` **최소 한 번** (유실 없음, 중복 가능) ← **우리 기본**
  - `2` 정확히 한 번 (가장 안전하지만 무거움)
- **Retained(보관)**: 토픽에 **마지막 메시지를 저장** → 새로 구독한 쪽이 즉시 최근값을 받음.
- **Last Will(유언)**: 기기가 비정상으로 끊기면, 브로커가 미리 등록해둔 "유언" 메시지를 대신 발행 → **오프라인 감지**(하트비트 보완).
- **Persistent Session(지속 세션)**: 구독자가 잠깐 끊겨도 브로커가 메시지를 **보관**했다가 재접속 시 전달 → 오프라인 버퍼링.
- **우리 용도**: 기기↔BE **전 구간**(업링크 telemetry/event/ai/heartbeat, 다운링크 cmd).

### 8-4. Mosquitto

- **무엇**: 가장 널리 쓰이는 **오픈소스 MQTT 브로커**(Eclipse 재단). 가볍고 단순.
- **역할**: 우리 MQTT 메시지의 **중개 우체국**. Docker 컨테이너로 띄움.
- **대안**: EMQX·HiveMQ(대규모·기능 많음). **우리 규모엔 Mosquitto가 딱**.
- **보안**: 디바이스별 계정/인증서 + **토픽 ACL**(누가 어떤 토픽에 pub/sub 가능한지) → "기기는 자기 어항 토픽만"(BE-FR-020) 강제.

### 8-5. WebSocket & STOMP (왜 안 썼나)

- **WebSocket**: 브라우저↔서버 **양방향 지속 연결**. 채팅·협업처럼 양쪽이 실시간으로 주고받을 때.
- **STOMP**: WebSocket 위에 **토픽 Pub/Sub을 얹은** 메시징 프로토콜(주로 브라우저용).
- **우리가 안 쓴 이유**: 대시보드는 **서버→브라우저 단방향**이면 충분 → 더 단순한 **SSE**로 대체. (기기 제어 같은 양방향은 **MQTT**가 담당하므로 브라우저 채널에 양방향이 불필요)

### 8-6. SSE (Server-Sent Events) ⭐ (BE→브라우저)

- **무엇**: **서버→클라이언트 단방향 실시간 푸시**. HTTP 기반. 브라우저는 내장 `EventSource`, **React Native는 `react-native-sse` 폴리필**로 받음(우리는 RN).
- **특징**:
  - **단방향** (서버가 계속 밀어줌, 클라이언트→서버는 REST로)
  - **자동 재연결 내장** (끊기면 클라이언트가 알아서 다시 연결)
  - **앱 백그라운드/종료 시엔 끊김** → 그때 위험알림은 **FCM**이 담당(8-7b 참조)
  - **표준 HTTP** → 기존 JWT 인증 그대로 사용(간단)
  - 텍스트(JSON) 전송
- **이벤트 타입**: `event: sensors` / `data: {...}` 형태로 종류 구분 → 클라이언트가 타입별로 처리.
- **우리 용도**: BE→대시보드 실시간(sensors·alerts·ai·devices).
- **비유**: 서버가 트는 **일방향 생중계 자막** — 시청자는 받기만.

```js
// React Native 사용 예 (react-native-sse — JWT를 헤더로!)
import EventSource from 'react-native-sse';
const es = new EventSource('https://api/.../tanks/1/stream', {
  headers: { Authorization: `Bearer ${jwt}` },
});
es.addEventListener('sensors', e => console.log(JSON.parse(e.data)));
```

### 8-7. 비교표 — SSE vs WebSocket/STOMP vs MQTT

| | 방향 | 주 사용처 | 우리 |
|---|---|---|---|
| **SSE** | 서버→클라 **단방향** | 앱/브라우저 실시간 수신 | ✅ BE→앱(포그라운드) |
| **WebSocket/STOMP** | **양방향** | 앱/브라우저 양방향(채팅 등) | ✕ (불필요) |
| **MQTT** | **양방향 Pub/Sub** | **IoT 기기** 통신 | ✅ 기기↔BE |
| **FCM** | 서버→앱 **단방향(푸시)** | 앱 **백그라운드** 알림 | ✅ 위험알림(앱 꺼짐) |

> 넷 다 "실시간"이지만, **누구와(앱 vs 기기) / 방향(단방향 vs 양방향) / 앱 상태(포그라운드 vs 백그라운드)** 가 달라서 용도별로 나눠 씀. 특히 **SSE는 앱 켜졌을 때, FCM은 앱 꺼졌을 때** — 둘이 짝.

### 8-7b. FCM (Firebase Cloud Messaging) ⭐ (BE→앱, 백그라운드)

- **무엇**: 구글의 **모바일 푸시 알림** 서비스. 서버가 앱에 알림을 보내면 **앱이 꺼져 있어도** OS 알림으로 뜸.
- **왜 필수**: SSE·WebSocket·MQTT는 **앱이 백그라운드로 가면 OS가 연결을 끊음** → 앱 종료 시 위험알림을 못 줌. FCM만 이걸 해결(OS 레벨 전달).
- **동작**: 앱이 FCM에서 **토큰** 발급 → BE에 등록(`POST /api/v1/devices/push-token`) → BE가 `Firebase Admin SDK`로 그 토큰에 발송 → 구글 FCM 서버가 폰에 전달.
- **우리 용도**: 앱 **백그라운드·종료** 시 위험 알림(BE-FR-010). 포그라운드 실시간은 SSE.
- **Android(Galaxy) 주의**: 삼성 배터리 최적화가 알림을 지연/차단 → **high-priority** 발송 + 데모 폰 배터리 예외 처리.
- **비유**: SSE = 앱 켜고 볼 때 생중계 자막 / FCM = 앱 꺼놔도 오는 **문자 알림**.

### 8-8. Redis

- **무엇**: **인메모리 키-값 저장소**(메모리에 둬서 매우 빠름).
- **우리 용도**:
  - **최신상태 캐시(L2)**: 대시보드가 자주 읽는 현재값을 DB 대신 빠르게.
  - **알림 중복방지**: `SET NX` + **TTL**(만료시간) 키로 "5분에 한 번만"(BE-FR-012).
  - (확장 시) 다중 서버 간 pub/sub relay.
- **TTL(Time To Live)**: 키에 수명을 줘서 시간 지나면 자동 삭제 → 중복방지·임시데이터에 유용.

### 8-9. Caffeine & L1/L2 캐시

- **Caffeine**: **자바 앱 내부(JVM)** 인메모리 캐시 라이브러리. Redis보다 더 가까움(네트워크도 안 탐).
- **L1/L2 개념**: 캐시를 계층으로.
  - **L1 = Caffeine**(앱 안, 가장 빠름) → 없으면 **L2 = Redis**(공유) → 없으면 **DB**.
- **우리 용도**: Redis가 죽어도 **L1(Caffeine)으로 대시보드 생존**(FIX-4 부분장애 격리).

### 8-10. 그 외 한 줄 정리

| 용어 | 무엇 |
|---|---|
| **JWT** | 서명된 로그인 토큰. 사용자 인증(위조 불가). |
| **Flyway** | DB 스키마 버전 관리(마이그레이션 SQL 파일). "구조를 코드로". |
| **JPA / QueryDSL** | JPA=객체-DB 매핑(ORM), QueryDSL=타입안전 동적 쿼리. |
| **Resilience4j** | 서킷브레이커·타임아웃·bulkhead로 장애 격리. |
| **Micrometer / Tracing** | 메트릭 수집 + traceId로 요청 흐름 추적. |
| **파티셔닝** | 큰 테이블을 시간(월)별로 쪼갬 → 조회 빠르고 오래된 건 통째 삭제. |
| **멱등(Idempotent)** | 같은 요청이 여러 번 와도 결과가 한 번과 동일(중복 저장 방지). |

