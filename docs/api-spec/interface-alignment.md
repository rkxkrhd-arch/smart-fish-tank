# 파트별 인터페이스 정합 맵 — FE · HW · AI ↔ BE

> Jira: **S15P11E205-4** · 상태: **파트 정합 회의용 · Jetson=Option A 확정(2026-07-22)** · 최종 갱신: 2026-07-22
> 목적: 지금 흩어져 있는 각 파트(FE·HW·AI)의 **BE 인터페이스 계약**을 한 장으로 모아 서로 맞춰본다.
> 근거: [`endpoint-draft.md`](./endpoint-draft.md)(REST 최종본) · [`erd-diff-report.md`](./erd-diff-report.md) · [`system-architecture.md`](../system-architecture.md) · [`tech-stack-decision.md`](../tech-stack-decision.md) · ERD(`-37:docs/erd.sql`)

---

## 0. 한 장 요약 — 누가 BE와 어떤 채널로 붙나

```mermaid
flowchart TB
    FE["📱 FE (React Native 앱)"]
    BE["⚙️ BE (Spring)"]
    BROKER[("MQTT 브로커")]
    LLM["🤖 AI · LLM"]
    CAM["🎥 Jetson 영상 서버"]

    subgraph edge["HW 엣지"]
        RPI["RPi5 게이트웨이"]
        JET["Jetson 비전"]
    end

    %% FE ↔ BE
    FE -->|"REST 조회·명령·설정"| BE
    BE -->|"FCM 푸시"| FE

    %% MQTT 업링크 / 다운링크
    RPI -->|"telemetry · event · status · heartbeat"| BROKER
    JET -->|"vision → vision_result"| BROKER
    BROKER --> BE
    BE -->|"cmd (다운링크)"| BROKER
    BROKER --> RPI

    %% AI LLM (BE 내부 호출)
    BE <-->|"내부 호출 → ai_report"| LLM

    %% 라이브 영상 (BE 우회 직결)
    BE -.->|"인가 URL만 발급"| FE
    FE -.->|"영상 바이트 직결"| CAM
    JET -.-> CAM
```

| 파트 | 채널 | 방향 | BE가 저장하는 곳 |
|---|---|---|---|
| **FE** | REST / MQTT / FCM | 요청-응답 + 실시간 구독 + 푸시 | 전 도메인 |
| **HW (RPi5)** | **MQTT** | 업링크(기기→BE) + 다운링크(BE→기기) | `sensor_reading`, `actuator_event`, `alert`, `device.last_seen_at` |
| **HW (Jetson 비전)** | **MQTT** `/ai` | 업링크(비전결과→BE) | `vision_result` |
| **AI (LLM)** | BE 내부 호출 | BE→AI(input) → AI→BE(output) | `ai_report` |
| **Jetson (영상)** | FE 직결 | Jetson→FE (BE는 인가 URL만) | — (BE 미저장) |

> ✅ **Jetson=Option A 확정**: 폐기된 것은 **무거운 증거 스냅샷(JPEG)뿐**. Jetson **비전결과(활동량·개체수(**발행하지 않음 — 항상 NULL**) = 가벼운 구조화 데이터)는 MQTT `/ai`으로 수신·유지**. AI 소스가 **둘**로 나뉜다 — ①Jetson 비전결과(구조화, `vision_result`) ②BE LLM(센서 기반 요약·추론, `ai_report`). 라이브 영상은 FE↔Jetson 직결이되 BE가 인가 URL을 발급(`GET /tanks/{id}/camera`).

---

## 1. FE (React Native 앱) ↔ BE

**채널 3종**: REST(요청-응답) · **MQTT**(앱이 직접 구독하는 실시간 센서값) · FCM(푸시 알림) — ~~SSE 는 폐기~~

### 1-1. 화면 → 사용하는 엔드포인트

| FE 화면 | 요구사항 | 엔드포인트 |
|---|---|---|
| 대시보드 첫 화면 | FE-001/002/013/015 | `GET /tanks/{id}/state` (canonical: 센서최신+액추에이터+RPI5연결) |
| 수질 그래프 | FE-004 | `GET /tanks/{id}/sensors/history?sensorType=&period=1h..1y` |
| **행동 그래프(활동량)** | **FE-005** | **`GET /tanks/{id}/vision/history`** (Jetson 비전결과) · 최신 활동량은 `/state` · 개체수 축은 사용하지 않음(**발행 안 함 — 항상 NULL**) |
| **라이브 영상** | (데모) | **`GET /tanks/{id}/camera`** (BE 인가 URL → FE↔Jetson 직결) |
| 이벤트 오버레이(급여·장치·알림 시점) | FE-006 | `GET /tanks/{id}/actuators/events`, `GET /tanks/{id}/alerts` |
| 위험 알림 목록/상세 | FE-007/008 | `GET /tanks/{id}/alerts`, `GET /alerts/{id}`, `GET /alerts/{id}/ai-report` |
| 알림 확인/해결 | FE-007 | `POST /alerts/{id}/acknowledge`·`/resolve` |
| 설정 변경 | FE-009 | `GET·PUT /tanks/{id}/settings` |
| 수동 장치 제어 | FE-010 | `POST /tanks/{id}/commands` (+ 폴링 `GET .../commands/{id}`) |
| 급여 일정 관리 | FE-011 | `/tanks/{id}/feeding-schedules` CRUD |
| 염도 수동 입력 | FE-012 | `POST /tanks/{id}/salinity` |
| 사육 생물 관리 | FR-001 | `/tanks/{id}/livestock` CRUD |
| 합사 정보 | FE-016 | `GET /tanks/{id}/cohabitation?speciesId=`, `GET /species` |
| 실시간 갱신(포그라운드) | FE-003/004 | **앱이 MQTT `telemetry` 직접 구독** (SSE 폐기) |
| 백그라운드 위험 푸시 | (BE-FR-010) | `POST /devices/push-token` 등록 → FCM 수신 |

### 1-2. ~~SSE 이벤트 (앱 포그라운드)~~ — **폐기 (2026-07-31)**

> SSE 는 구현하지 않는다. 앱이 MQTT `telemetry` 를 직접 구독하고, 알림은 FCM, 명령 결과는 폴링을 쓴다. 아래는 이력.

| event | 페이로드 | FE 처리 |
|---|---|---|
| `sensors` | `{sensorType,value,unit,status,measuredAt}` | 대시보드 실시간 갱신 |
| `actuators` | `{actuatorId,type,state,...}` | 장치 상태 갱신 + **수동명령 결과 회신** |
| `alerts` | `{alertId,alertType,severity,status,...}` | 알림 배지·토스트 |
| `ai` | `{reportId,alertId,status:READY}` | → `GET /alerts/{id}/ai-report` 재조회 |

### 1-3. FE 정합 확인 항목
- [x] ~~SSE `ai` 이벤트~~ → **FCM 푸시로 READY 통지**. FE 가 받고 재조회 (비동기 UX).
- [x] 수동명령 결과는 **폴링 `GET /commands/{id}`** 로 확정 (SSE 폐기).
- [ ] ⚠️ **보충펌프 표시 충돌** — FE-002는 보충펌프 상태, FE-010은 펌프 수동제어를 요구하나 ERD `actuator`에 **REFILL_PUMP 없음**(§4). HW/owner 정합 전까지 FE는 보충펌프 UI 보류.
- [ ] `Period` = 1h/24h/7d/30d/**90d/1y** (그래프 기간 셀렉터).

---

## 2. HW (RPi5 엣지) ↔ BE

**채널: MQTT (Mosquitto)** · QoS1 · persistent session · Last Will · 멱등키. **REST ingest 없음.**
인증: 브로커 레벨 디바이스 자격증명 + **토픽 ACL**("기기는 자기 어항 토픽만", BE-FR-020).

### 2-1. MQTT 토픽 계약

| 방향 | 토픽 | 내용 | BE 저장 | 근거 |
|---|---|---|---|---|
| 업링크 | `smartfishtank/e205/telemetry` | 주기 센서 배치(10초, 전 센서 스냅샷) | `sensor_reading`(+집계) | BE-FR-002/003 |
| 업링크 | `smartfishtank/e205/event` | 이상 이벤트 즉시(임계초과·센서오류·수위) | `alert` | BE-FR-010, HW-FR-013 |
| 업링크 | `smartfishtank/e205/status` | 액추에이터 ON/OFF·원인·결과 | `actuator_event` | BE-FR-005, HW-FR-012 |
| 업링크 | `smartfishtank/e205/heartbeat` | 온라인 상태 | `device.last_seen_at` | BE-FR-017 |
| 업링크 | **`smartfishtank/e205/ai`** | **Jetson 비전결과(활동량·개체수(**발행하지 않음 — 항상 NULL**)·model)** | **`vision_result`** | **AI-FR-004~007** |
| 다운링크 | `smartfishtank/e205/cmd` | 수동명령·설정 push (best-effort) | (from `device_command`) | BE-FR-008/009 |

> ✅ **Jetson=Option A**: `/ai` 토픽은 Jetson이 발행(구독은 BE). `device.device_type`에 **JETSON 추가**(RPI5, JETSON). 폐기된 것은 스냅샷 REST ingest뿐 — 비전 **구조화 결과**는 MQTT로 유지. MQTT 토픽명은 **`/ai`** 다 (2026-07-30 확정 — AI 발행부·EC2 ACL 모두 `/ai`).

### 2-2. 페이로드 스키마 정합 (HW ↔ BE 확정 필요)

| 토픽 | 필드(초안) — **HW팀과 확정 대상** |
|---|---|
| telemetry | `{ tankId, measuredAt, readings:[{sensorType(TEMPERATURE/PH/AMMONIA/WATER_LEVEL/SALINITY), value, unit, status}], correlationId }` |
| event | `{ tankId, occurredAt, alertType(WATER_QUALITY/LEAK/SENSOR/DEVICE), sensorType?, severity, message }` |
| status | `{ tankId, actuatorType(HEATER/COOLING_FAN/AIR_PUMP/FEEDER), action(ON/OFF), cause(SCHEDULE/MANUAL/AUTO), amount_g?, result(SUCCESS/FAILED), startedAt, endedAt? }` |
| heartbeat | `{ tankId, deviceType:RPI5\|JETSON, sentAt }` |
| **vision** | `{ tankId, detectedAt, activityLevel, objectCount(**발행하지 않음 — 항상 NULL**), model, correlationId }` (QoS1, Jetson 발행) |
| cmd | `{ tankId, commandId, commandType(TURN_ON/TURN_OFF/FEED_NOW/SET_TARGET_TEMP), actuatorType?, payload:{targetTemp?/amount_g?} }` |

### 2-3. HW 정합 확인 항목
- [ ] **멱등키** — telemetry는 `(tank_id, sensor_type, measured_at)` UNIQUE로 재전송 중복 흡수. HW는 재전송 시 **동일 measured_at 유지** 필수(FIX-2, BE-FR-018).
- [ ] **염도(SALINITY)** — HW가 직접 측정? ERD상 SALINITY는 **파생(수위+baseline)** 또는 사용자 수동입력. HW telemetry에 SALINITY를 넣을지/뺄지 확정.
- [ ] ⚠️ **REFILL_PUMP** — HW엔 보충펌프(HW-FR-008~010) 존재하나 BE `actuator` enum엔 없음. 엣지 자율제어라 status만 보고할지, 아예 BE 미보고할지 확정.
- [ ] **cmd 최종 형식**(payload 키)·**Last Will 페이로드**·**correlationId 전파**(관찰가능성 FIX-6) 확정.
- [ ] 설정 push(BE-FR-008) — `cmd`로 setpoint 내려주는 형식 확정(로컬 캐시 보유용).

---

## 3. AI ↔ BE — **소스 2개** (Jetson 비전결과 + BE LLM)

AI 데이터는 서로 다른 **두 소스**에서 온다. 혼동 금지.

| 소스 | 정체 | 채널 | 저장 | 요구사항 |
|---|---|---|---|---|
| **①Jetson 비전결과** | 활동량·개체수(**발행하지 않음 — 항상 NULL**) = **구조화 데이터** | **MQTT `/ai`** | `vision_result` | AI-FR-004~007, FE-005 |
| **②BE LLM** | 알림당 센서 기반 **요약·추론(자연어)** | BE 내부 호출 | `ai_report` | (LLM 신설) |

### 3-0. Jetson 비전결과 (소스 ①)

```
Jetson CV(탐지·추적·활동량 계산)
   → MQTT smartfishtank/e205/ai 발행 (QoS1)
   → BE 저장: vision_result{ activity_level, object_count(**발행 안 함 — 항상 NULL**), model, detected_at }
   → FE 노출: GET /tanks/{id}/vision/history(FE-005 행동그래프) + 최신 활동량은 /state 포함
```

> Jetson 인증: `device.device_type=JETSON`(RPi5와 동일 게이트웨이 레지스트리 방식). 라이브 영상은 별개 — `GET /tanks/{id}/camera`로 BE가 인가 URL만 발급, 바이트는 FE↔Jetson 직결.

### 3-1. BE LLM 리포트 (소스 ②) — 생성 흐름

```
alert 생성(BE, 이상감지 BE-FR-021)
   → ai_report(status=PENDING) 생성 (UNIQUE: alert당 1건)
   → BE가 input_context 조립: [현재 센서값 + 24h 추세 + 어종 컨텍스트(marine_species/tank_livestock)]
   → AI(LLM) 호출  ── 비동기 ──▶  analysis + recommendation + model
   → ai_report READY 저장
   → FCM 푸시(READY 통지) → FE가 GET /alerts/{id}/ai-report 조회
   (실패 시 status=FAILED)
```

### 3-2. BE ↔ AI 계약 (확정 필요)

| 구분 | 내용 |
|---|---|
| **입력(BE→AI)** `input_context` | `{ tank:{size,volumeLiter}, livestock:[{species,quantity}], latest:[{sensorType,value,status}], trend24h:{sensorType:[{bucket,avg,min,max}]}, alert:{alertType,severity,sensorType,message} }` |
| **출력(AI→BE)** | `{ analysis:text(원인 추론), recommendation:text(조치), model:string }` |
| **상태** | `PENDING → READY \| FAILED` (`AiReportStatus`) |
| **저장** | `ai_report`(analysis·recommendation·input_context·model·generated_at) |
| **FE 노출** | `GET /alerts/{alertId}/ai-report` + FCM 푸시(READY 통지) |

### 3-3. AI 정합 확인 항목
- [ ] **input_context 스키마 확정** — BE가 넘길 필드/추세 범위(24h 고정?)·어종 컨텍스트 형태.
- [ ] **LLM 주체·모델** — 어떤 모델/서비스? `model` 문자열 규약. 동기/비동기·타임아웃·재시도(Resilience4j 서킷, FIX-4).
- [ ] **FAILED 처리** — 실패 시 FE 표기, 재생성 트리거 유무.
- [ ] **트리거 범위** — 모든 alert에 리포트? severity(예: WARNING↑)만? 비용/지연 고려.

### 3-4. Jetson 비전 정합 확인 항목 (소스 ①)
- [ ] **`/ai` payload 확정** — `activityLevel` 단위·산출식(AI-FR-004 1분 활동량). `objectCount`(**발행하지 않기로 확정 — 컬럼은 항상 NULL**).
- [ ] **먹이반응(AI-FR-007)** — 급여 이벤트(actuator_event FEEDER) 전후 활동량 비교 로직 위치(Jetson vs BE). vision_result에 별도 필드 필요 여부.
- [ ] **model 버전 규약**(AI-FR-010) · **correlationId 전파**(FIX-6).

---

## 4. 파트 공통 — 열린 충돌·정합 이슈 (회의 결론 필요)

| 이슈 | 관련 파트 | 내용 |
|---|---|---|
| ⚠️ **REFILL_PUMP** | HW · FE · BE | ERD `actuator`에 보충펌프 없음(엣지 자율제어) ↔ FE-002/010 요구. BE는 임의 엔드포인트 안 만듦 — HW/owner 정합 대기 |
| ✅ **Jetson 비전·행동분석** *(해결: Option A 확정)* | AI · FE · HW | **비전결과 MQTT `/ai` 수신 유지**. `vision_result` 테이블·`device_type=JETSON`·`GET /vision/history`·`GET /camera` 반영. 스냅샷(JPEG)만 계속 폐기 → [부록 A](#옵션-a--비전결과-유지-권장--확정) |
| **염도 측정 주체** | HW · FE · BE | 수동입력(FE-012) vs 파생(수위+baseline) vs HW 직접측정 — 단일화 |
| **tank_member 공유접근** | FE · BE | v1 defer(owner 단독). 다중 사용자 공유는 post-v1 |
| ✅ **카메라 라이브 영상** *(해결: Option A)* | FE | 바이트는 FE↔Jetson 직결, **BE는 `GET /tanks/{id}/camera`로 인가 URL만 발급** |

---

## 5. 파트별 다음 액션

| 파트 | 해야 할 것 |
|---|---|
| **FE** | `endpoint-draft.md` REST 계약 리뷰 · 폴링 UX 확정 · 보충펌프/행동그래프 보류 확인 |
| **HW** | §2-2 MQTT 페이로드 스키마 확정 · 멱등키(measured_at) 준수 · REFILL_PUMP·염도 보고 방침 |
| **AI** | (①Jetson) §3-4 `/ai` payload·활동량 산출 확정 · (②LLM) §3-2 input/output·모델/트리거/실패 정책 |
| **BE(본 세션)** | 위 확정 반영 → `openapi.yaml`(REST) + `README.md`(MQTT 계약) 작성 |

> MQTT 상세 계약은 openapi 밖 → `README.md`에 정식 편입 예정. 본 문서는 **파트 정합용 요약**.

---

# 부록: Jetson 비전 인터페이스 — **Option A 확정** (2026-07-22)

> ✅ **owner가 Option A(비전결과 유지)를 확정했다.** 아래 3옵션은 결정 근거로 보존. A는 본문(§0·§2·§3)과 `endpoint-draft.md`에 반영 완료. `-37` ERD는 `vision_result` 테이블·`device_type=JETSON` 추가 필요(관제탑 규격, -37 소유). `openapi.yaml`은 endpoint-draft owner 확인 후 착수.

## 핵심 구분 — 스냅샷 폐기 ≠ 비전결과 폐기

앞선 피벗이 버린 것과, 남겨둘 수 있는 것은 **다른 것**이다. 이 둘을 혼동하면 안 된다.

| 구분 | 정체 | 무게 | 채널 | 피벗 판정 |
|---|---|---|---|---|
| **증거 스냅샷** | 이상순간 JPEG 이미지 | 무거움(월 ~100MB) | REST multipart | ✅ **폐기됨** (snapshot 테이블·ingest 제거) |
| **비전 결과** | 활동량 지표·개체수(**발행하지 않음 — 항상 NULL**)·modelVersion = **구조화 데이터** | 가벼움(JSON 몇 줄) | **MQTT** | ❓ **별개 — 살릴 수 있음** (owner 결정) |

Jetson HW는 실재하고, AI-FR-004~007(활동량·먹이반응)과 FE-005(행동 그래프)가 여기에 의존한다. 비전 결과는 telemetry처럼 **MQTT로 저렴하게 수신** 가능하므로, 스냅샷을 버렸다고 해서 자동으로 버려지는 게 아니다.

## 세 가지 옵션

### 옵션 A — 비전결과 유지 (권장) ✅ 확정

Jetson이 비전 결과를 MQTT로 발행 → BE 저장 → FE 행동그래프. 라이브 영상 인가도 복구.
**→ owner 채택. 확정 규격은 아래 [확정 규격] 참조.**

| 건드리는 것 | 내용 |
|---|---|
| **요구사항** | AI-FR-004~007·FE-005 **충족(원형 복구)** |
| **ERD** *(-37 소유, 제안만)* | 신규 테이블 예: `vision_result{ tank_id, activity_level, object_count(**발행 안 함 — 항상 NULL**), detected_at, model }`. `device.device_type`에 **JETSON 추가**(또는 별도 vision 디바이스 인증) |
| **엔드포인트** *(endpoint-draft 반영 대기)* | `GET /tanks/{id}/vision/history`(FE-005 행동그래프) · 최신 활동량은 `/tanks/{id}/state`에 포함 · `GET /tanks/{id}/camera` **인가 엔드포인트 되살림**(FE↔Jetson 직결 URL 발급) |
| **MQTT** | 업링크 토픽 `smartfishtank/e205/ai` 신설(또는 기존 `/ai` 복구). 페이로드: `{ tankId, detectedAt, activityLevel, objectCount(**발행하지 않음 — 항상 NULL**), modelVersion }` |
| 👍 장점 | 요구사항 원형 유지 — 행동분석·먹이반응·행동그래프 전부 데모 가능. Jetson HW 활용 |
| 💰 비용 | 최다 — 신규 테이블 + MQTT 토픽 + Jetson 인증 + 엔드포인트 3종. **-37 ERD 변경 필요** |
| 🎬 데모 실현성 | 비전결과는 가벼워 **실현 가능**. 라이브 영상은 "같은 네트워크" 전제(기존 데모 범위와 동일) |

### 옵션 B — 완전 제거

현재 상태 유지. 비전·행동분석을 v1에서 공식 제외.

| 건드리는 것 | 내용 |
|---|---|
| **요구사항** | AI-FR-004~007·FE-005를 **v1 스코프에서 공식 제외**(문서화) |
| **ERD** | 변경 없음(현행) |
| **엔드포인트** | 변경 없음. AI = **BE LLM `ai_report`만** |
| **MQTT** | vision/ai 토픽 없음 |
| 👍 장점 | 최소 범위 — BE·HW·AI 작업 최소, 스코프 명확 |
| 💰 비용 | 요구사항 축소를 공식화해야 함. **Jetson HW 유휴**(실재 장비 미활용) |
| 🎬 데모 실현성 | 가장 단순·확실. 단 **행동분석/행동그래프 데모 없음** |

### 옵션 C — 영상만

Jetson은 라이브 영상만(FE 직결 + 인가). 비전결과 BE 미수신, 행동분석 제외.

| 건드리는 것 | 내용 |
|---|---|
| **요구사항** | 행동분석(AI-FR-004~007·FE-005) 제외 · **라이브 영상 시청만** 제공 |
| **ERD** | `vision_result` 불필요. `device_type`에 JETSON 추가는 **선택**(영상 인가용) |
| **엔드포인트** | `GET /tanks/{id}/camera` **인가만 되살림** · `vision/history` 없음 |
| **MQTT** | 비전결과 미수신(토픽 없음) |
| 👍 장점 | 라이브 영상 데모 가능하면서 BE 부담은 작음(인가 URL만) |
| 💰 비용 | `camera` 엔드포인트 + Jetson 인가. 행동분석은 여전히 없음 |
| 🎬 데모 실현성 | 영상 데모는 "같은 네트워크" 전제. **행동 그래프(FE-005)는 빈손** |

## 옵션별 영향 한눈에

| | AI-FR-004~007 | FE-005 행동그래프 | 라이브 영상 | ERD 변경(-37) | 신규 엔드포인트 |
|---|---|---|---|---|---|
| **A 유지(권장) ✅확정** | ✅ | ✅ | ✅(인가) | 필요(vision_result·JETSON) | vision/history·camera |
| **B 제거** | ❌ 제외 | ❌ 제외 | ❌ | 없음 | 없음 |
| **C 영상만** | ❌ 제외 | ❌ 제외 | ✅(인가) | 선택(JETSON만) | camera |

## [확정 규격] Option A — 두 세션 공통 (관제탑 하달, 2026-07-22)

**① 신규 테이블 `vision_result`** *(-37 소유, ERD 반영 요청 대상)*
```sql
vision_result (
  vision_id         BIGINT       PK AUTO_INCREMENT,
  tank_id           BIGINT       NOT NULL,          -- FK -> tank
  activity_level    INT,                            -- 활동량 지표
  object_count      INT,                            -- 감지 개체수 (발행 안 함 — 항상 NULL)
  model             VARCHAR(50),                    -- 모델버전
  detected_at       DATETIME(3)  NOT NULL,
  created_at        DATETIME(3)  NOT NULL,
  KEY idx_vision_tank_time (tank_id, detected_at)
)
```
**② `device.device_type`** ENUM = **`RPI5, JETSON`** (JETSON 추가).
**③ MQTT** 업링크 `smartfishtank/e205/ai`, QoS1, payload
`{ tankId, detectedAt, activityLevel, objectCount(**발행하지 않음 — 항상 NULL**), model, correlationId }`.
**④ FE 노출** — `GET /tanks/{id}/vision/history`(FE-005) + 최신 활동량은 `/tanks/{id}/state` 포함.
**⑤ 라이브 영상** — `GET /tanks/{id}/camera`(인가 URL 발급, FE↔Jetson 직결). **스냅샷/증거이미지는 계속 폐기**(비전결과와 다름).

> 반영 상태: `interface-alignment.md`(본문 §0·§2·§3) ✅ · `endpoint-draft.md` ✅ · `-37` ERD `vision_result`·JETSON = **요청 대상** · `openapi.yaml` = owner 확인 후.
