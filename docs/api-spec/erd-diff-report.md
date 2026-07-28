# ERD 재검증 — 엔드포인트 초안 변경점 리포트 (리뷰용)

> Jira: **S15P11E205-4 (API 명세서 작성)** · 상태: **DRAFT — 결정 대기**
> 작성: 2026-07-22 · 대상: [`endpoint-draft.md`](./endpoint-draft.md)
> 기준 ERD: `db-infra-S15P11E205-37:docs/erd.sql` (commit 7e2919a, 19개 테이블)
>
> **목적:** ERD 확정(아키텍처 피벗 반영 — 카메라 스냅샷 폐기 → LLM `ai_report`)에 맞춰 엔드포인트 초안을 재검증한 변경점 diff.
> 이 리포트의 결정(§C)을 확정하면 `endpoint-draft.md` → `openapi.yaml` 순으로 반영한다.

---

## 기준 ERD 테이블 (19개)

`user` · `tank` · `tank_member` · `device`(RPI5) · `push_token` · `actuator` · `actuator_event` · `device_command` · `sensor_reading` · `sensor_reading_1m` · `sensor_reading_1h` · `sensor_reading_1d` · `alert` · `tank_setting` · `feeding_schedule` · `ai_report` · `marine_species` · `tank_livestock` · `audit_log`

**핵심 피벗 (ERD에 이미 확정됨)**
- 카메라 스냅샷 개념 폐기 — `snapshot` 테이블 없음.
- AI 재정의 — `ai_report` = **알림(alert)당 1건**의 LLM 요약·추론(`status` PENDING/READY/FAILED, `analysis`, `recommendation`, `input_context`).
- 디바이스 — `device_type` = **RPI5 전용**(Jetson 제외, 영상은 FE↔Jetson 직결).

---

## A. 엔드포인트 변경

### 🗑️ 삭제 (REMOVE)

| 대상 | 근거 |
|---|---|
| `POST /ingest/snapshots`, `GET /tanks/{id}/snapshots`, `/snapshots/{id}` | snapshot 테이블 폐기. Jetson `device_type` 제외 → REST ingest 소멸 |
| `GET /tanks/{id}/ai/history` | AI 행동 시계열 테이블 없음. AI는 `ai_report`(알림당 1건)로 재정의 |
| `GET /tanks/{id}/salinity` (이력) | 별도 염도 테이블 없음. SALINITY는 `sensor_reading`의 한 타입 → `sensors/history?sensorType=SALINITY`로 대체 |

### ➕ 추가 (ADD)

| 엔드포인트 | 백킹 테이블 / 근거 |
|---|---|
| `GET·POST /tanks/{id}/livestock`, `DELETE /tanks/{id}/livestock/{id}` | `tank_livestock` — 초안에 없던 **사육 생물 CRUD**(FR-001, 합사·대시보드 기반) |
| `GET /alerts/{alertId}/ai-report` | `ai_report` — 알림 상세로서의 LLM 요약·추론 |
| *(옵션)* `GET /tanks/{id}/members` 등 | `tank_member` — 공유 접근 관리(FR-020). v1 포함 여부 결정 필요(§C-4) |

### ✏️ 수정 (MODIFY)

| 초안 | ERD 반영 |
|---|---|
| `/tanks/{id}/devices` | → **`/tanks/{id}/actuators`** (ERD `actuator`. `device`는 RPI5 게이트웨이라 혼동 회피) |
| `/tanks/{id}/devices/history` | → **`/tanks/{id}/actuators/events`** (`actuator_event`) |
| `/tanks/{id}/feeding-logs` | `actuator_event`(cause·`amount_g`, FEEDER 필터) 기반 뷰로 정의 |
| `POST /tanks/{id}/salinity` | **재정의**: `tank_setting.baseline_salinity`/`baseline_at` 갱신 + SALINITY `sensor_reading` 기록 |
| `/tanks/{id}/stream` `event: ai` | → **`ai_report` READY 통지**로 재정의 (sensors·devices·alerts 유지) |
| `/tanks/{id}/state`·시스템상태 | RPI5(+BE)만. **Jetson 제외**(직결 영상, BE 미추적) — FE-015 정정 |
| `/tanks/{id}/camera` | Jetson `device` 제외·백킹 없음 → **v1 삭제 권장**(결정 §C-2) |

---

## B. 스키마·enum 정합 (ERD와 정확히 일치)

### enum 정정

| 초안 | ERD 확정값 |
|---|---|
| `SensorType: TEMP...` | **`TEMPERATURE`**/PH/AMMONIA/WATER_LEVEL/SALINITY |
| `SensorStatus`(단일) | **센서별 파생 문자열** — AMMONIA:`SAFE/ALERT/ALARM/TOXIC`, SALINITY:`LOW/OPTIMAL/HIGH`, 그외:`NORMAL/WARNING/CRITICAL` |
| `DeviceType/DeviceState` | **`ActuatorType`**:HEATER/COOLING_FAN/AIR_PUMP/FEEDER, **`ActuatorState`**:ON/OFF/UNKNOWN (FAN→COOLING_FAN, REFILL_PUMP·ERROR·LOCKED 제거) |
| *(신규)* `AlertType` | WATER_QUALITY/LEAK/SENSOR/DEVICE |
| *(신규)* 명령 | `CommandType`:TURN_ON/TURN_OFF/FEED_NOW/SET_TARGET_TEMP, `ValidationResult`:ACCEPTED/REJECTED, `DispatchStatus`:SENT/FAILED/PENDING |
| *(신규)* `TankSize` | CUBE_30/CUBE_45/JA2_STANDARD/JA2_MEDIUM/JA2_WIDE |
| *(신규)* 어종 | `Aggression`:PEACEFUL/SEMI_AGGRESSIVE/AGGRESSIVE, `Diet`:OMNIVORE/CARNIVORE/HERBIVORE, `CareLevel`:EASY/MEDIUM/HARD |
| *(신규)* 기타 | `AiReportStatus`:PENDING/READY/FAILED, `UserStatus`:ACTIVE/SUSPENDED, `Platform`:ANDROID |
| `AlertSeverity`·`AlertStatus` | INFO/WARNING/CRITICAL ✅ · OPEN/ACKNOWLEDGED/RESOLVED ✅ (유지) |

### 스키마 shape 정정

- **`Alert`** — 실제 컬럼은 `message·triggered_at·last_alert_at·acknowledged_by/at·resolved_at`뿐. 초안의 **`currentValue`/`thresholdValue`/자동조치 컬럼 제거**. 그 상세(현재값·기준값·조치, FE-008)는 **`ai_report`**(analysis·recommendation·input_context)에서 온다.
- **`AiReport`**(신규) — status·analysis·recommendation·input_context·model·generated_at. 기존 `AiResult`(행동분석형) 폐기.
- **`Actuator`/`ActuatorEvent`**(DeviceStatus/DeviceEvent 대체) — +`feed_g_per_sec`·`amount_g`·`cause`(SCHEDULE/MANUAL/AUTO)·`cause_ref`·`result`.
- **`Command`** — command_type·actuator_id·payload(JSON)·validation_result·reject_reason·dispatch_status.
- **`Tank`** — +owner_id·tank_size·volume_liter·setup_date·description.
- **`TankSetting`** — target_temp/ph/salinity_min·max·baseline_salinity·baseline_water_level·baseline_at·auto_control_enabled·alert_config(JSON).
- **`Species`** — ERD `marine_species` 전 필드(reef_safe·care_level·care_note 포함).
- **`Livestock`**(신규) — species_id·nickname·quantity·added_at.
- **삭제 스키마** — `Snapshot`, 기존 `AiResult`, `SalinityRecord`(별도 테이블 없음).

---

## C. 결정 필요 (회의/승인 항목)

| # | 항목 | 선택지 | 비고 |
|---|---|---|---|
| 1 | **네이밍** | `/actuators` vs `/devices` 유지 | device는 RPI5, actuator는 물리장치, push-token은 폰 — "device" 3중 의미 충돌 |
| 2 | **카메라 스트림** | v1 삭제 vs 설정값 URL 스텁 유지 | 백킹 테이블 없음 |
| 3 | **AI 리포트 노출** | 알림 상세 임베드 vs 별도 `GET /alerts/{id}/ai-report` vs 둘 다 | `ai_report`는 알림당 1건 |
| 4 | **공유 접근** | `tank_member` 멤버 관리 엔드포인트 v1 포함 여부 | FR-020 |
| 5 | **⚠️ REFILL_PUMP 갭** | 요구사항 vs ERD 충돌 확정 | `actuator` enum에 **보충펌프 없음**. 그러나 FE-002(보충펌프 상태)·FE-010(펌프 수동제어) 요구. ERD는 보충펌프를 **엣지 자율제어라 BE 미추적**으로 본 듯 → owner 확인 필요 |
| 6 | **기간 확장** | `Period`에 장기(`90d`/`1y`) 추가 여부 | `sensor_reading_1d` 집계 존재 |
| 7 | **급여 이력** | `/feeding-logs` 유지 vs `/actuators/events?type=FEEDER` 통합 | 급여 실행이 `actuator_event`로 흡수됨 |

---

## 다음 단계

1. 위 §C 7개 항목 결정 → `endpoint-draft.md` 업데이트.
2. 확정 후 `openapi.yaml`(OpenAPI 3.0) 작성.
3. push·merge는 사람 허락 전까지 금지. 파일 수정·로컬 커밋은 승인 후.
