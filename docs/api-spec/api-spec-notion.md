# SmartFishTank REST API v1 — 엔드포인트 명세 (노션용)

상태: FINAL DRAFT · Jetson=Option A 확정(2026-07-22) · Jira S15P11E205-4

> 노션 붙여넣기 방법: 이 파일은 `···` → Import → Markdown & CSV 로 업로드하면 표·제목이 깨지지 않고 들어갑니다. (표 셀의 이스케이프 파이프와 `<br/>` 를 모두 제거한 노션 호환 버전입니다.)

contract-first: FE(React Native)와 BE가 이 계약을 보고 병렬 구현한다. 근거: system-architecture.md · tech-stack-decision.md · 요구사항 명세서 · ERD(-37 erd.sql, 19 테이블).

---

## 0. 관제탑 확정 결정 (2026-07-22)

| 번호 | 결정 | 반영 |
|---|---|---|
| 1 | 네이밍 | 물리장치 = /actuators, 이력 = /actuators/events (device 3중 의미 충돌 제거) |
| 2 | 스냅샷 | 증거 스냅샷(JPEG) 삭제 — 무거운 이미지 폐기. camera는 Option A로 부활 |
| 3 | AI 리포트 | 별도 GET /alerts/{alertId}/ai-report. 알림 상세엔 aiReportStatus·reportId만. FCM 푸시로 ai_report READY 통지 |
| 4 | 공유접근 | defer(post-v1). owner 자동 멤버 소유모델만. 멤버 CRUD는 v1 제외 |
| 5 | REFILL_PUMP | ERD 따름(보충펌프 BE 미추적=엣지 자율제어). 열린 충돌 FE-002/FE-010 정합 필요 |
| 6 | 기간 확장 | Period = 1h / 24h / 7d / 30d / 90d / 1y (90d·1y는 sensor_reading_1d 집계) |
| 7 | 급여 | 실행 이력 = /actuators/events?type=FEEDER 통합, /feeding-logs 삭제. 급여 예약 CRUD는 유지 |
| 8 | Jetson=Option A | 비전결과 MQTT /vision 유지 → GET /vision/history 추가 · GET /camera 인가 부활 · /state에 최신 활동량 포함 |
| a | 알림 전이 | 액션 서브리소스 POST /acknowledge · /resolve 유지 (상태머신 가드) |
| b | 최신상태 | /tanks/{id}/state 통합 = canonical(대시보드 첫화면) + /sensors/latest 유지 |
| c | MQTT | openapi paths에 넣지 않음. README에 MQTT 토픽·페이로드 계약 별도 정리 |

그 외 잠정: 인증 = email+password 단순(소셜 없음) · 어항 등록/삭제 v1 포함 · commands 결과 회신 = 폴링 GET /commands/{id} (SSE 폐기).

---

## 1. 공통 규약

| 항목 | 값 |
|---|---|
| Base path | /api/v1 |
| 응답 봉투 | 모든 응답 ApiResponse = success, data, error, timestamp, traceId |
| 사용자 인증 | bearerAuth : Authorization: Bearer JWT (email+password 로그인) |
| 디바이스 인증 | REST 경로 없음. 기기(RPI5/Jetson)와 BE는 MQTT. 브로커 인증+ACL은 README |
| 시간 | UTC ISO-8601, BE-NFR-010 |
| 페이지네이션 | page, size, sort → 응답에 PageMeta |
| 권한 | 모든 /tanks/{tankId}/ 하위는 tank_member 소속 검사(BE-FR-020), 미인가 403 |
| 버전 | URL /v1 + springdoc-openapi codegen, BE-NFR-011 |

응답 봉투 예시:

```json
{
  "success": true,
  "data": {},
  "error": null,
  "timestamp": "2026-07-22T04:15:00.000Z",
  "traceId": "b1a2c3d4"
}
```

실패 시 error = { "code": "TANK_FORBIDDEN", "message": "타인 어항 접근", "details": [] } 이고 data는 null.

---

## 2. 엔드포인트 (8개 도메인, 32 path item, 43 operation)

### 1) 인증·사용자 · BE-FR-001 / BE-FR-020

| 번호 | Method | Path | 설명 | 인증 |
|---|---|---|---|---|
| 1 | POST | /auth/signup | 회원가입 (email+password+nickname) | public |
| 2 | POST | /auth/login | 로그인, access/refresh 발급 | public |
| 3 | POST | /auth/refresh | access 토큰 재발급 | refresh |
| 4 | POST | /auth/logout | 로그아웃 (+ FCM 토큰 해제) | JWT |
| 5 | GET | /users/me | 내 정보 조회 | JWT |
| 6 | PATCH | /users/me | 내 정보 수정 (nickname 등) | JWT |

### 2) 어항·센서·이력·설정·급여예약·생물 · BE-FR-001/003/004/005/007/008/013/014/016/017

| 번호 | Method | Path | 설명 | 근거 |
|---|---|---|---|---|
| 7 | GET | /tanks | 내 어항 목록 | FR-001 |
| 8 | POST | /tanks | 어항 등록 (owner 자동 tank_member 등록) | FR-001 |
| 9 | GET | /tanks/{tankId} | 어항 상세 (tank_size·volume·setup_date 포함) | FR-001 |
| 10 | PATCH | /tanks/{tankId} | 어항 정보 수정 | FR-001 |
| 11 | DELETE | /tanks/{tankId} | 어항 삭제 | FR-001 |
| 12 | GET | /tanks/{tankId}/state | 최신 통합 상태 (canonical). 센서 최신값 + 액추에이터 상태 + 최신 활동량(vision_result) + RPI5·Jetson·BE 연결상태 | FR-004, FE-001/002/005/015 |
| 13 | GET | /tanks/{tankId}/sensors/latest | 최신 센서값 전체 | FR-004, FE-013 |
| 14 | GET | /tanks/{tankId}/sensors/history | 시계열. 파라미터 sensorType, period=1h/24h/7d/30d/90d/1y | FR-007, FE-004 |
| 15 | GET | /tanks/{tankId}/actuators | 액추에이터 상태 목록 (HEATER, COOLING_FAN, AIR_PUMP, FEEDER) | FE-002 |
| 16 | GET | /tanks/{tankId}/actuators/events | 액추에이터 이벤트 이력. 파라미터 type, from, to. 급여 실행이력 포함(type=FEEDER) | FR-005, FE-005/006 |
| 17 | GET | /tanks/{tankId}/context | 복합 조회. 파라미터 at. 해당 시각대 수질+급여+장치 상관 | FR-016 |
| 18 | POST | /tanks/{tankId}/salinity | 염도 수동 입력 (SG/ppt). baseline_salinity·baseline_at 갱신 + SALINITY sensor_reading 기록 | FR-014, FE-012 |
| 19 | GET | /tanks/{tankId}/settings | 설정 조회 | FR-008 |
| 20 | PUT | /tanks/{tankId}/settings | 설정 변경 (목표수질·자동제어·알림 임계) | FR-008, FE-009 |
| 21 | GET | /tanks/{tankId}/feeding-schedules | 급여 예약 목록 | FR-013 |
| 22 | POST | /tanks/{tankId}/feeding-schedules | 급여 예약 등록 | FR-013, FE-011 |
| 23 | PATCH | /tanks/{tankId}/feeding-schedules/{scheduleId} | 급여 예약 수정 (시각·급여량·활성화) | FR-013 |
| 24 | DELETE | /tanks/{tankId}/feeding-schedules/{scheduleId} | 급여 예약 삭제 | FR-013 |
| 25 | GET | /tanks/{tankId}/livestock | 사육 생물 목록 (어종·별명·수량) | FR-001 |
| 26 | POST | /tanks/{tankId}/livestock | 사육 생물 추가 | FR-001 |
| 27 | PATCH | /tanks/{tankId}/livestock/{livestockId} | 사육 생물 수정 (수량·별명) | FR-001 |
| 28 | DELETE | /tanks/{tankId}/livestock/{livestockId} | 사육 생물 삭제 | FR-001 |

염도 이력 조회는 별도 엔드포인트 없이 GET /sensors/history?sensorType=SALINITY 로 조회.

### 3) ~~실시간 SSE · BE-FR-006~~ — 폐기 (2026-07-31)

SSE 는 구현하지 않는다. 센서 실시간은 앱이 MQTT 를 직접 구독하고, 알림은 FCM, 명령 결과는 폴링으로 처리한다. 아래는 이력.

| 번호 | Method | Path | 설명 |
|---|---|---|---|
| ~~29~~ | ~~GET~~ | ~~/tanks/{tankId}/stream~~ | 폐기 — SSE 스트림. event 종류 sensors, actuators, alerts, ai. JWT + 어항권한 검사 후 연결, text/event-stream. 미인가 403 |

SSE 이벤트 종류:

| event | 내용 |
|---|---|
| sensors | 센서 측정값 (sensorType, value, unit, status, measuredAt) |
| actuators | 액추에이터 상태 변화 (수동명령 결과 회신 겸용) |
| alerts | 알림 생성/상태변화 |
| ai | ai_report READY 통지 (reportId, alertId, status=READY). FE가 GET /alerts/{id}/ai-report 재조회 |

### 4) 디바이스(폰)·푸시 FCM · BE-FR-010

| 번호 | Method | Path | 설명 |
|---|---|---|---|
| 30 | POST | /devices/push-token | FCM 토큰 등록 (user 매핑, platform=ANDROID) |
| 31 | DELETE | /devices/push-token | FCM 토큰 해제 |

### 5) 알림 상태전이 + AI 리포트 · BE-FR-010/011

| 번호 | Method | Path | 설명 |
|---|---|---|---|
| 32 | GET | /tanks/{tankId}/alerts | 알림 목록. 파라미터 status, severity, type, page, size |
| 33 | GET | /alerts/{alertId} | 알림 상세 (message·현재상태 + aiReportStatus·reportId만, 본문 임베드 없음) |
| 34 | POST | /alerts/{alertId}/acknowledge | OPEN → ACKNOWLEDGED |
| 35 | POST | /alerts/{alertId}/resolve | → RESOLVED (역전이 금지 가드) |
| 36 | GET | /alerts/{alertId}/ai-report | LLM 요약·추론 (status, analysis, recommendation, input_context, model, generated_at). PENDING이면 본문 null |

상태전이: OPEN → ACKNOWLEDGED → RESOLVED (역전이 금지).

### 6) 수동제어 · BE-FR-009 / FE-010

| 번호 | Method | Path | 설명 |
|---|---|---|---|
| 37 | POST | /tanks/{tankId}/commands | 수동 명령 (command_type, actuator_id, payload). 권한·안전검증 후 best-effort MQTT 발행 |
| 38 | GET | /tanks/{tankId}/commands/{commandId} | 명령 상태 폴링 (dispatch_status). 결과 회신의 유일한 수단 (SSE 폐기) |

### 7) Jetson 비전·라이브 영상 · AI-FR-004~007 / FE-005 (Option A)

| 번호 | Method | Path | 설명 |
|---|---|---|---|
| 39 | GET | /tanks/{tankId}/vision/history | 행동 그래프. 파라미터 period=1h/24h/7d/30d/90d/1y. 활동량 시계열 (vision_result). objectCount(**발행하지 않음 — 항상 NULL**)이므로 개체수 축은 의미없음 |
| 40 | GET | /tanks/{tankId}/camera | 라이브 영상 인가 URL 발급 (BE는 인가만, 바이트는 FE-Jetson 직결). 스냅샷 아님 |

비전결과 수신은 REST 아님. Jetson이 MQTT smartfishtank/e205/ai 로 발행.

### 8) 합사 · BE-FR-019 / FE-016

| 번호 | Method | Path | 설명 |
|---|---|---|---|
| 41 | GET | /tanks/{tankId}/cohabitation | 합사 위험도. 파라미터 speciesId. 현재 사육생물 vs 후보종 점수 + 근거 |
| 42 | GET | /species | 해수 어종 레퍼런스 목록. 파라미터 q(검색) |
| 43 | GET | /species/{speciesId} | 어종 상세 (min_tank, 수온/pH/염도 범위, aggression, diet, reef_safe, care_level, care_note) |

---

## 3. 공통 스키마

| 그룹 | 스키마 |
|---|---|
| 공통 | ApiResponse, ErrorResponse, PageMeta |
| 인증 | SignupRequest, LoginRequest, RefreshRequest, TokenResponse, UserProfile, UserUpdateRequest |
| 어항 | Tank, TankCreateRequest, TankUpdateRequest, TankState |
| 센서 | SensorLatest, SensorHistoryPoint, SensorHistoryResponse |
| 액추에이터 | Actuator, ActuatorEvent |
| 복합 | TankContext (수질·급여·장치 상관, AI 미포함) |
| 염도/설정 | SalinityInputRequest, TankSetting, TankSettingUpdateRequest |
| 급여예약 | FeedingSchedule, FeedingScheduleCreateRequest, FeedingScheduleUpdateRequest |
| 생물 | Livestock, LivestockCreateRequest, LivestockUpdateRequest |
| 알림 | Alert(목록), AlertDetail(+aiReportStatus·reportId), AiReport |
| 비전(Jetson) | VisionResult, VisionHistoryResponse, CameraStreamUrl |
| 명령 | CommandRequest, Command |
| 푸시 | PushTokenRequest |
| 합사 | Species, CohabitationResult |

VisionResult 필드는 -37 ERD vision_result 테이블과 1:1 일치: vision_id, tank_id, activity_level, object_count(**발행 안 함 — 항상 NULL**), model, detected_at, created_at.

삭제된 스키마: Snapshot(무거운 JPEG), SalinityRecord, DeviceStatus/DeviceEvent(Actuator로 대체). 주의: AiResult는 폐기했으나 비전결과는 VisionResult로 유지(스냅샷 ≠ 비전결과).

### Enum (ERD 정확 일치)

| Enum | 값 |
|---|---|
| SensorType | TEMPERATURE, PH, AMMONIA, WATER_LEVEL, SALINITY |
| SensorStatus | 센서별 파생 문자열. AMMONIA는 SAFE/ALERT/ALARM/TOXIC, SALINITY는 LOW/OPTIMAL/HIGH, 그외 NORMAL/WARNING/CRITICAL |
| ActuatorType | HEATER, COOLING_FAN, AIR_PUMP, FEEDER |
| ActuatorState | ON, OFF, UNKNOWN |
| ActuatorCause | SCHEDULE, MANUAL, AUTO |
| CommandType | TURN_ON, TURN_OFF, FEED_NOW, SET_TARGET_TEMP |
| ValidationResult | ACCEPTED, REJECTED |
| DispatchStatus | SENT, FAILED, PENDING |
| AlertType | WATER_QUALITY, LEAK, SENSOR, DEVICE |
| AlertSeverity | INFO, WARNING, CRITICAL |
| AlertStatus | OPEN, ACKNOWLEDGED, RESOLVED |
| AiReportStatus | PENDING, READY, FAILED |
| TankSize | CUBE_30, CUBE_45, JA2_STANDARD, JA2_MEDIUM, JA2_WIDE |
| Aggression | PEACEFUL, SEMI_AGGRESSIVE, AGGRESSIVE |
| Diet | OMNIVORE, CARNIVORE, HERBIVORE |
| CareLevel | EASY, MEDIUM, HARD |
| Period | 1h, 24h, 7d, 30d, 90d, 1y |
| UserStatus | ACTIVE, SUSPENDED |
| Platform | ANDROID |
| DeviceType | RPI5, JETSON (JETSON=비전 게이트웨이, Option A) |
| DeviceOnlineStatus | ONLINE, OFFLINE (RPI5·Jetson last_seen_at 파생, FR-017) |

### 기간별 조회 라우팅

| Period | 소스 테이블 |
|---|---|
| 1h | sensor_reading (원본) |
| 24h | sensor_reading_1m |
| 7d, 30d | sensor_reading_1h |
| 90d, 1y | sensor_reading_1d |

### 에러코드표 (초안)

| code | HTTP | 의미 |
|---|---|---|
| VALIDATION_ERROR | 400 | 요청 검증 실패 |
| UNAUTHORIZED | 401 | 인증 없음/만료 |
| TANK_FORBIDDEN | 403 | 타인 어항 접근 차단 (BE-FR-020) |
| TANK_NOT_FOUND | 404 | 어항 없음 |
| ALERT_NOT_FOUND | 404 | 알림 없음 |
| SPECIES_NOT_FOUND | 404 | 어종 없음 |
| LIVESTOCK_NOT_FOUND | 404 | 사육 생물 없음 |
| ALERT_INVALID_TRANSITION | 409 | 알림 상태 역전이 시도 |
| COMMAND_UNSAFE | 422 | 안전조건 위반 명령 |
| AI_REPORT_NOT_READY | 409 | ai_report 아직 PENDING |
| INTERNAL_ERROR | 500 | 서버 오류 |

### securitySchemes

bearerAuth : type http, scheme bearer, bearerFormat JWT (사용자, email+password 로그인).
디바이스 API Key securityScheme 없음. 기기와 BE는 MQTT 브로커 인증+ACL (README 참조).

---

## 4. 미해결·열린 항목

| 항목 | 상태 |
|---|---|
| 열린 충돌 REFILL_PUMP | ERD actuator enum에 보충펌프 없음(엣지 자율제어로 BE 미추적). 그러나 FE-002(보충펌프 상태 표시)·FE-010(펌프 수동제어)와 충돌. HW/owner 정합 필요. 확정 전까지 임의 엔드포인트 생성 안 함 |
| 공유접근(tank_member) | defer(post-v1). owner 자동 멤버 소유모델만. 멤버 초대/조회/삭제 API는 owner 확인 후 별도 추가 |
| Jetson 비전(Option A 확정) | vision_result 테이블·device_type=JETSON·MQTT /vision·GET /vision/history·GET /camera 반영. -37 ERD에 vision_result·JETSON 추가 요청 필요(테이블은 -37 소유) |
| MQTT 계약 | openapi 밖. README에 토픽(telemetry, event, status, heartbeat, vision, cmd)·페이로드·QoS·인증 정리 예정. vision payload = tankId, detectedAt, activityLevel, objectCount(**발행하지 않음 — 항상 NULL**), model, correlationId. QoS1 |

---

## 5. 다음 단계

1. 본 최종본 owner 확인.
2. 확인 후 openapi.yaml (OpenAPI 3.0) 작성.
3. 이어서 README.md (MQTT 계약 + 사용 가이드).
4. push·merge 금지(사람 허락 전). 로컬 커밋은 (S15P11E205-4) 키로 가능.
