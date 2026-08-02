# S15P11E205-231 액추에이터 실제 상태 — 설계 및 설계 검증 보고서

브랜치 `be-feature/S15P11E205-231-actuator-status` · 분기 기준 `d0308bc` · **현재 origin/develop = `9befd0f`(-190·-189 연속 머지, 이 브랜치는 여러 커밋 뒤처져 있음 — 리베이스는 구현·커밋 후)** · 작성 2026-08-02

---

## 세 줄 요약 (멈출 때마다 갱신 · 최종 2026-08-02 `9befd0f` 반영)

- **한 것** — 설계·반박 검증(§5, 11건) 뒤 **구현 완료**(§14). 마이그레이션·도메인·수신 서비스·조회 API·ACL 까지 전부 작성, `compileJava`/`compileTestJava` exit 0, 액추에이터 **테스트 18개 전부 통과**(락 경유 실행 확인). 구현 중 `Map.of` 의 `get(null)` NPE 를 발견해 방어(§14). `MqttClientManager` 는 -195 소유라 손대지 않고 **배선 지점을 §13 에 문서화**.
- **다음 할 것** — 로컬 `mqtt-local` 왕복 검증(브로커 재기동이 필요해 1883 공유 세션과 순서 조율 필요) → 커밋 직전 전체 테스트 1회 + 리베이스.
- **막힌 것** — (a) EC2 aclfile 에 `backend_e205` 의 `device/*` 읽기 권한이 없어 **운영 검증 불가**(HW팀 소유·요청 필요), (b) 브로커 재기동 순서 조율 대기. ~~D1 승인 대기~~ → 소유권 배정(2026-08-02)으로 `actuator` 스키마가 내 소유가 되어 진행함.

---

## 1. 표기 규칙

| 표기 | 뜻 |
|---|---|
| **[확인]** | 이 세션에서 해당 파일을 직접 열어 행 번호까지 대조한 사실 |
| **[추정]** | 코드/문서에서 추론했으나 실행·실측으로 확인하지 못한 것 |
| **[결정필요]** | 내가 정할 수 없거나, 정했으나 관제탑 승인이 있어야 하는 것 |

---

## 2. 직접 대조한 근거

| # | 사실 | 근거 (파일:행) | 표기 |
|---|---|---|---|
| F1 | HW 가 장치 상태를 발행하는 토픽은 `smartfishtank/e205/device/cooler` · `/device/air` · `/device/water-pump` | `smartFishTank_HW/topics.py:5,8-10` + `config.py:14` (`AQUARIUM_ID="e205"`) | [확인] |
| F2 | payload 는 `{"state": "ON"|"OFF"}`, **QoS 1 · retain=True** | `auto_control_runtime.py:126-144` | [확인] |
| F3 | HW 가 제어하는 장치는 셋뿐 — `cooler` · `air` · `waterPump`. **히터는 없다** | `device_controller.py:23` | [확인] |
| F4 | `actuator.type` ENUM = `HEATER · COOLING_FAN · AIR_PUMP · FEEDER`, `current_state` ENUM = `ON · OFF · UNKNOWN` | `V1__init.sql:76-88` | [확인] |
| F5 | `actuator` 에 **`(tank_id, type)` 유니크 제약이 없다**. 인덱스는 `idx_actuator_tank (tank_id)` 하나뿐 | `V1__init.sql:86` | [확인] |
| F6 | **`actuator` 시드 행이 0건이다.** 전 마이그레이션에 `INSERT INTO actuator` 가 없다 | `db/migration/*` 전체 grep 결과 0건 | [확인] |
| F7 | 자바 코드에 액추에이터 관련 클래스가 **하나도 없다** (`/actuator/health` 는 Spring Boot Actuator 로 무관) | `backend/src/main` 전체 grep | [확인] |
| F8 | 구독 목록은 5개(`commandResult · feederStatus · telemetry · ai · heartbeat`), 핸들러 분기는 3개(`telemetry · ai · heartbeat`) | `MqttClientManager.java:118-119`, `:167-175` | [확인] |
| F9 | 구독은 `ApplicationReadyEvent` 에서 한다. `@PostConstruct` 금지 사유가 주석에 실측과 함께 남아 있다 | `MqttClientManager.java:42-62` | [확인] |
| F10 | 로컬 ACL 에 **`device/*` 행이 어느 계정에도 없다.** 있는 것은 `commands/device/#` (BE→Pico 명령) 뿐 | `infra/mosquitto/acl:32`(raspi read), `:50`(backend write) | [확인] |
| F11 | `MqttTopics.state()` = `smartfishtank/e205/state` 를 "출력·기능·자동제어 상태(retain=true)" 로 정의 | `MqttTopics.java:73-76` | [확인] |
| F12 | 그런데 **HW `topics.py` 에 `state` 상수가 없다.** `status/connection` · `ack` · `commands/*` 도 없다 | `smartFishTank_HW/topics.py` 전문 | [확인] |
| F13 | `MqttTopicsTest` 가 토픽 수를 `15` 로 고정한다. 토픽을 추가하면 이 테스트가 깨진다(의도된 신호) | `MqttTopicsTest.java:35`, `:142-145` | [확인] |
| F14 | 어항 식별은 `DEMO_TANK_ID = 1L` 상수 관행. `tank_id=1` 은 V2 가 시드했다 | `TelemetryService.java:33-37`, `V2__...sql:71-73` | [확인] |
| F15 | 조회 API 관행 = `@RequestMapping("/api/v1/tanks/{tankId}/sensors")` + `ApiResponse.ok(...)`, 컨트롤러에 인가 코드 없음(체인이 처리) | `SensorQueryController.java:27-38` | [확인] |
| F16 | 계약서가 이미 `GET /tanks/{tankId}/actuators` 를 "액추에이터 상태 목록 (HEATER·COOLING_FAN·AIR_PUMP·FEEDER)" · FE-002 로 정의 | `docs/api-spec/endpoint-draft.md:84` | [확인] |
| F17 | ERD 정합 문서가 `REFILL_PUMP` 를 ENUM 에서 **제거**했고, 그 결정에 **"[열린 충돌] FE-002/FE-010 과 정합 필요"** 딱지가 붙어 있다 | `erd-diff-report.md:63`, `endpoint-draft.md:21` | [확인] |
| F18 | FE 하드코딩 위치 — `devices: Device[]` 4개 리터럴 (히터 ON / 냉각팬 OFF / 에어펌프 ON / 급여기 ON) | `mobile/app/(tabs)/home.tsx:21-53` | [확인] |
| F19 | Flyway `out-of-order: true`. 실질 위험은 번호가 아니라 **"같은 테이블을 두 브랜치가 동시에 ALTER"** | `application.yml:26-42` | [확인] |
| F20 | 로컬 브로커는 `allow_anonymous false`. 계정 4개(backend/raspi/jetson/frontend_ro)에 더미 비번을 심는다 | `infra/mosquitto/setup-local-broker.sh` | [확인] |

---

## 3. 설계 — 세 덩어리

### 덩어리 ①  MQTT 구독·분기 (`MqttClientManager` 최소 수정)

> ⛔ **이 절은 폐기됐다 — §13 이 대신한다.** 2026-08-02 소유권 배정으로 `MqttClientManager` 는
> S15P11E205-195 전용이 됐다. 이 브랜치는 그 파일을 **전혀 건드리지 않고** 핸들러만 완성했고,
> 토픽 상수도 `MqttTopics` 가 아니라 `actuator/mqtt/ActuatorTopics` 에 두었다.
> 아래 4 hunk 계획은 배선 담당이 참고할 기록으로만 남긴다.

**공용 파일이고 S15P11E205-195(급여)가 같은 파일을 동시에 고치고 있다.** 충돌 면적을 줄이기 위해 수정을 **4 hunk 로 한정**한다. 그 이상은 건드리지 않는다.

| hunk | 위치 | 내용 |
|---|---|---|
| H1 | 필드 (`:26-30` 근처) | `private final ActuatorStateService actuatorStateService;` 한 줄 |
| H2 | 생성자 (`:34-40`) | 파라미터 1개 + 대입 1줄 |
| H3 | 구독 목록 (`:118-119`) | `List.of(...)` 에 `MqttTopics.deviceCoolerState(), deviceAirState(), deviceWaterPumpState()` 3개 추가 |
| H4 | 분기 (`:167-175`) | `else if` **한 블록**만 추가 |

H4 를 토픽 3개짜리 `else if` 3개가 아니라 **한 블록**으로 두는 것이 핵심이다. 충돌 시 재적용할 텍스트가 작아진다.

```java
} else if (MqttTopics.isDeviceState(topic)) {
    actuatorStateService.handle(topic, payload);
}
```

`MqttTopics` 에 `isDeviceState(String)` 판별자를 두어, 토픽→장치 지식이 `MqttClientManager` 로 새지 않게 한다. **-195 가 먼저 머지되면 rebase 후 위 4 hunk 를 그대로 재적용한다** — 각 hunk 가 독립적이라 수동 병합이 어렵지 않다.

> ⚠️ `MqttTopics` 도 -195 와 겹칠 수 있다. 신규 메서드는 파일 **맨 끝의 "⛔ 넣지 말 것" 주석 블록 바로 위**에 새 섹션으로 몰아 넣어, 기존 메서드 사이에 끼워 넣지 않는다.

`MqttTopicsTest.CONTRACT_TOPIC_COUNT` 는 `15 → 18` 로 올리고 리터럴 대조 3줄을 추가한다 [F13]. 이 숫자 변경도 -195 와 충돌 지점이다 — 숫자 하나라 병합은 쉽다.

**ACL 거부는 감지되지 않는다** [F10, §5-B]. 방어선은 `MqttTopicsTest` 리터럴 고정과 로컬 `mqtt-local` 왕복 테스트뿐이라는 기존 판단을 그대로 따른다.

### 덩어리 ②  수신 상태 저장 (`ActuatorStateService`)

- 패키지: `com.smartfishtank.actuator` (`entity` · `repository` · `service` · `controller` · `dto`) — `sensor` 패키지 구조를 따른다.
- 어항 식별: 토픽에 어항 정보가 없다 → `DEMO_TANK_ID = 1L` 상수. `TelemetryService.java:33-37` 과 **같은 근거·같은 관행** [F14].
- 흐름: `토픽 → ActuatorType 매핑 → JSON 파싱({"state":...}) → ActuatorState 파싱 → (tank_id, type) 행 UPDATE`.
- **예외를 절대 밖으로 내보내지 않는다.** `TelemetryService` 와 동일한 이유 — Paho 콜백에서 escape 하면 연결이 끊기고 이후 모든 메시지가 조용히 멈춘다.
- 파싱 실패·미지의 state 문자열은 **무시하고 WARN 만 남긴다.** `UNKNOWN` 으로 덮어쓰지 않는다 — 쓰레기 한 건 때문에 멀쩡한 마지막 상태를 잃는 것이 더 나쁘다.
- `retained` 를 **거르지 않는다.** telemetry 는 retained 를 알림 판정에서 제외하지만(`TelemetryService.java:121`), 여기서는 retained 가 **바로 우리가 원하는 값**이다 — 구독 즉시 마지막 상태를 얻는 것이 목적이다. 대신 §5-I 의 stale 문제를 `updatedAt` 노출로 처리한다.
- ~~`@Transactional` 은 서비스 메서드에 붙인다~~ → **구현에서 뒤집었다. 붙이지 않는다**(§14).
  단일 행 UPDATE 라 `SimpleJpaRepository.save` 자체 트랜잭션으로 충분하고, 안 붙이면
  `TelemetryService.java:65-79` 가 기록한 rollback-only 함정을 아예 만나지 않는다.

**토픽 ↔ ENUM 매핑과 그 근거:**

| HW 토픽 | HW 내부 키 | `actuator.type` | 근거 |
|---|---|---|---|
| `device/cooler` | `cooler` | `COOLING_FAN` | ERD 정합 문서가 `FAN → COOLING_FAN` 개명을 명시(`erd-diff-report.md:63`). 냉각 장치가 이 하나뿐이라 대응이 1:1 이다 |
| `device/air` | `air` | `AIR_PUMP` | 이름·의미 모두 직접 대응 |
| `device/water-pump` | `waterPump` | **없음 → `WATER_PUMP` 신설 제안** | §7-D1 |
| — (없음) | — | `HEATER` | HW 가 히터를 제어하지 않는다 [F3]. 영원히 `UNKNOWN` |
| `status/feeder` (별도) | — | `FEEDER` | **-195 소유. 이 티켓에서 핸들러를 붙이지 않는다** |

### 덩어리 ③  조회 API `GET /api/v1/tanks/{tankId}/actuators`

`SensorQueryController` 관행을 그대로 따른다 [F15]. 계약서에 이미 정의된 경로다 [F16].

```json
{ "success": true,
  "data": { "actuators": [
    { "type": "HEATER",      "state": "UNKNOWN", "updatedAt": null },
    { "type": "COOLING_FAN", "state": "OFF",     "updatedAt": "2026-08-02T05:11:03.412Z" },
    { "type": "AIR_PUMP",    "state": "ON",      "updatedAt": "2026-08-02T05:10:58.220Z" },
    { "type": "FEEDER",      "state": "UNKNOWN", "updatedAt": null }
  ] } }
```

- **배열은 항상 고정 길이·고정 순서로 내려간다.** DB 행이 없어도 `UNKNOWN` 으로 채운다. FE 가 4칸 그리드를 그리는데 배열 길이가 들쭉날쭉하면 레이아웃이 흔들린다.
- **데이터가 없는 장치(`HEATER`)는 `UNKNOWN` 이다.** ENUM 에 `UNKNOWN` 이 이미 있다 [F4]. `ON` 을 지어내는 지금 코드보다 정직하고, 하드코딩 제거라는 이 티켓의 목적에 맞는다. FE 는 회색 "정보 없음" 으로 그린다(§7-D3).
- **`updatedAt` 을 추가로 내린다.** FE 요청은 `type` + `state` 뿐이지만, retained 특성상 **RPi 가 죽어도 마지막 값이 살아 있는 것처럼 보인다**(§5-I). 판단 재료를 안 주면 FE 가 죽은 값을 최신값으로 그린다. 필드 추가는 하위호환이라 FE 가 무시해도 무해하다.
- **🔴 인가 (2026-08-02 `9befd0f` 반영으로 전면 수정 — 이전 판의 서술은 틀렸다. §12-① 참조)**
  - `SecurityConfig.PUBLIC_PATHS` 에는 **아무것도 추가하지 않는다.** `"/api/v1/tanks/**"` 가 이미 있어 내 경로는 필터를 그냥 통과한다 → **-189 가 넣은 `alerts` 두 줄과 충돌할 일이 없다.**
  - 대신 **컨트롤러에서 직접 검사한다.** `@RequestHeader("X-User-Id") Long userId` + `TankAccessGuard.verifyMember(tankId, userId)`. -189 가 세운 관행 그대로다.
  - 헤더는 **`required` 기본값(필수)** 으로 둔다. `required=false`·`defaultValue` 를 쓰면 헤더를 빠뜨린 요청이 남의 어항 상태를 읽는다.
  - 반환은 `TankAccessGuard` 가 정한 대로 — 어항 없음 `TANK_NOT_FOUND`(404), 남의 어항 `TANK_FORBIDDEN`(403). 두 `ErrorCode` 는 develop 에 이미 있다(`ErrorCode.java:21-22`, 확인).

### 덩어리 ④  마이그레이션 (신규 — 지시에 없었으나 ①②③ 이 성립하려면 필수)

`V20260802_231__actuator_water_pump_and_seed.sql`
(2026-08-02 관제탑 규칙 — `V<날짜>_<티켓번호>__<설명>`. 순번 방식은 8세션 동시 진행에서 반드시 충돌한다. 티켓 번호는 전역 유일하다. 이 파일은 **아직 생성 전**이라 개명할 것이 없다):

1. `ALTER TABLE actuator MODIFY type ENUM('HEATER','COOLING_FAN','AIR_PUMP','WATER_PUMP','FEEDER') NOT NULL;` — §7-D1 승인 시
2. `ALTER TABLE actuator ADD UNIQUE KEY uq_actuator_tank_type (tank_id, type);` — [F5] 없으면 중복 행이 생긴다
3. `INSERT ... ON DUPLICATE KEY UPDATE` 로 tank 1 의 행을 `UNKNOWN` 으로 시드 — [F6] 없으면 API 가 빈 배열을 낸다. V2 의 관용구를 그대로 쓴다

> ⚠️ Flyway 실질 위험은 번호가 아니라 **동일 테이블 동시 ALTER** 다 [F19]. **-195(급여)가 `actuator`/`actuator_event` 를 ALTER 하는지 관제탑이 확인해 줘야 한다** — §7-D4.

### 덩어리 ⑤  ACL (로컬만 수정 가능)

`infra/mosquitto/acl` 에 아래를 추가하고, **EC2 에도 같은 줄이 필요하다는 주석**을 반드시 단다.

```
# [EC2 요청 필요] backend_e205 읽기 3줄 — HW 자동제어 장치 상태 수신(S15P11E205-231)
topic read  smartfishtank/e205/device/cooler
topic read  smartfishtank/e205/device/air
topic read  smartfishtank/e205/device/water-pump
```

**추가로 `raspi_e205` 의 write 3줄도 넣어야 한다** — §5-A 참조. 이건 EC2 에는 이미 있다고 전달받았으나 우리 로컬 사본에 누락된 것이므로, 주석에서 "EC2 에 이미 있음 / 로컬 사본 누락 보정" 으로 구분 표기한다.

---

## 4. 테스트 계획

| 대상 | 방식 | 잡는 것 |
|---|---|---|
| `MqttTopicsTest` | 완전 리터럴 대조 3줄 + `CONTRACT_TOPIC_COUNT 15→18` | 토픽 오타 (조용한 실패의 유일한 방어선) |
| `ActuatorStateServiceTest` | 단위 — 토픽→타입 매핑, `ON/OFF` 파싱, **깨진 JSON·미지의 문자열이 기존 상태를 덮지 않음**, 예외 미전파 | 파싱·매핑 회귀 |
| `ActuatorQueryServiceTest` | 단위 — 행 0건이어도 고정 길이 배열, `HEATER=UNKNOWN` | 빈 배열 회귀 [F6] |
| 로컬 왕복 | 이미 떠 있는 `mqtt-local` 재사용 → `raspi_e205` 로 `device/*` retain 발행 → 앱 기동 → GET 확인 | **ACL·retained·Paho 스레드 전 구간**. ①의 조용한 실패를 실제로 잡는 유일한 수단 |

### 공유 자원 규칙 (2026-08-02 관제탑 공지 2 — 랩탑 여유 1.8G / 8세션 동시)

1. **🔴 `./gradlew test` 를 직접 부르지 않는다. 반드시 `/tmp/e205/runtest.sh` 를 쓴다** (2026-08-02 갱신 — 관제탑 신호제 → 파일 락 자동 직렬화로 전환). 워크트리의 `backend/` 에서 실행한다. `flock -w 3600` 이 한 번에 한 세션만 통과시키고 나머지는 자동 대기시킨다. 범위 지정은 인자를 그대로 넘긴다(`runtest.sh --tests ActuatorStateServiceTest`). **커밋 직전에는 인자 없이 전체로 한 번.** 우회 금지 — 두 세션이 동시에 Testcontainers 를 띄우면 WSL(5.8G, 여유 2G 안팎) 전체가 멎는다.
   - 컴파일만 확인할 때는 `compileJava` / `compileTestJava` 를 직접 써도 된다(컨테이너 없음). **단 §11-② 주의.**
2. **🔴 `setup-local-broker.sh` 를 실행하지 않는다.** 스크립트 첫 동작이 `docker rm -f mqtt-local` 이라 **다른 세션이 쓰는 브로커를 죽이고 새로 만든다.** 실측 — `mqtt-local` 은 지금 1883 에 떠 있다. 이미 있는 것을 그대로 쓴다.
3. **🔴 retain 발행 뒤에는 반드시 지운다.** `device/*` 는 retain=true 라 **내 테스트 메시지가 브로커에 영구히 남고, 이후 구독하는 모든 세션(-195·-232)이 그것을 받는다.** 내 세션이 끝나도 남는다. 각 토픽에 **길이 0 페이로드를 retain=true 로 발행**해 제거하는 것까지가 테스트 절차다.
4. **`MQTT_CLIENT_ID` 를 반드시 개인값으로 준다.** 기본값이 `be-e205-dev` 고정이다(`application.yml:93`). 두 세션이 기본값으로 붙으면 MQTT 규약상 **브로커가 먼저 붙은 쪽을 끊고**, `automaticReconnect=true`(`MqttClientManager.java:83`) 라 양쪽이 서로를 끊는 재연결 루프에 빠진다. 증상은 또 "조용히 메시지가 안 옴" 이다.

---

## 5. 설계 검증 — 반박 시도에서 나온 문제 11건

> 이 절은 "설계가 맞다" 를 보이는 곳이 아니라 **깨뜨리려 시도한 기록**이다. A·B·F 는 설계를 실제로 바꿨다.

### 🔴 A. ACL 3줄만 추가하면 로컬 검증이 여전히 실패한다 — **[확인]**
지시는 "backend_e205 읽기 3줄" 이었다. 그런데 로컬 ACL 에는 **raspi_e205 의 `device/*` write 행도 없다** [F10]. 로컬 브로커는 `allow_anonymous false` 라 [F20] 발행자도 계정이 필요한데, 시뮬레이터가 `raspi_e205` 로 붙어 `device/cooler` 에 발행하면 **거부되어 조용히 버려진다.** 3줄만 넣으면 "구독은 붙었는데 메시지가 안 온다" 는 증상이 그대로 재현되고, 원인이 ACL 인지 코드인지 구분할 수 없다. → **설계 변경: 로컬 ACL 에 raspi write 3줄도 넣는다(§3-⑤).**
※ 관제탑 전달과 레포 상태의 차이: 전달은 "EC2 에는 raspi write 가 있다" 였고, 우리 로컬 파일에는 **양쪽 계정 모두 없다.** EC2 사본이 아니라 로컬 누락으로 판단했다.

### 🔴 B. SUBACK 실패 코드로는 감지할 수 없다 — **[확인 / 전제 충돌]**
전달받은 전제는 "SUBACK 에 실패 코드가 오고 로그만 남는다" 였다. 그러나 레포에는 **정반대의 실측 기록**이 세 곳에 있다 — `MqttClientManager.java:99-102`, `MqttTopics.java:12-15`, `MqttTopicsTest.java:17-19`: *"mosquitto 2.1.2 는 계약에 없는 토픽도 **SUBACK 0(허가)** 으로 응답하고 전달 시점에 조용히 거른다."*
결론(예외 없음·조용한 실패)은 양쪽이 같지만 **메커니즘이 다르고, 이 차이가 대응을 가른다** — SUBACK 코드 검사(`IMqttToken.getGrantedQos()` 확인)는 전자에서는 유효한 방어책이지만 후자에서는 **아무것도 잡지 못한다.** 레포 실측을 따라 **SUBACK 검사를 방어책으로 채택하지 않았다.** → §7-D2 로 확인 요청.

### 🔴 C. 계약이 지정한 상태 채널(`state`)이 실제로는 죽어 있다 — **[확인]**
`MqttTopics.state()` 는 "출력·기능·자동제어 상태(retain=true)" 로 문서화돼 있다 [F11]. 그런데 **HW `topics.py` 에 `state` 상수가 아예 없다** [F12] — 아무도 발행하지 않는 토픽이다. 반대로 실제 발행되는 `device/*` 3종은 `MqttTopics` · `docs/api-spec/mqtt-topic-contract.md` · ACL **어디에도 없다.** 즉 계약서가 가리키는 채널은 비어 있고 진짜 채널은 미문서화 상태다. → 구현 시 `MqttTopics` 에 `device/*` 3종을 추가하고 계약 문서를 갱신한다. **`state()` 는 이 티켓에서 배선하지 않는다** — 구독해도 영원히 안 온다.

### D. HW 는 `control/config` 를 구독하는데 BE 는 `config/runtime` 을 발행한다 — **[확인 / 범위 밖]**
`topics.py` 의 유일한 하행 상수는 `CONTROL_CONFIG = ROOT + "/control/config"` 인데, `MqttTopics.configRuntime()` 은 `smartfishtank/e205/config/runtime` 이다 [F12, `MqttTopics.java:176-178`]. 어종별 임계값 하달이 **조용히 안 닿고 있을 가능성이 높다** [추정 — 실제 EC2 트래픽 미확인]. 이 티켓 범위 밖이므로 고치지 않고 **별도 티켓으로 보고만 한다.**

### E. `HEATER` 는 하드코딩이 아니라 애초에 관측 불가다 — **[확인]**
`device_controller.py:23` 의 `DEVICES` 에 히터가 없다 [F3]. 즉 FE 의 "히터 ON" 은 값이 틀린 게 아니라 **뒷받침하는 장치 자체가 없다.** 이 티켓을 "하드코딩을 실제 값으로 교체" 로만 이해하면 히터에서 반드시 막힌다. → `UNKNOWN` 으로 정직하게 내리되, **타일을 남길지 지울지는 FE 결정**(§7-D3).

### 🔴 F. 유니크 제약이 없어 upsert 가 중복 행을 만든다 — **[확인]**
`actuator` 의 인덱스는 `idx_actuator_tank (tank_id)` 하나뿐이다 [F5]. "없으면 INSERT, 있으면 UPDATE" 를 조회 후 분기로 구현하면, 재연결로 retained 3건이 동시에 들어올 때 경합으로 같은 `(tank_id, type)` 행이 둘 생길 수 있다 [추정 — Paho 콜백은 단일 스레드라 실제 경합 가능성은 낮으나, 앱 인스턴스가 둘이면 성립]. 그러면 조회가 어느 행을 읽을지 비결정적이 된다. → **설계 변경: 마이그레이션에 유니크 키를 추가한다(§3-④-2).**

### G. 시드가 없어 API 가 빈 배열을 낸다 — **[확인]**
`INSERT INTO actuator` 가 전 마이그레이션에 0건 [F6]. 시드 없이 조회 API 만 만들면 **하드코딩을 지운 자리에 빈 화면이 남는다** — 지금보다 나쁜 상태다. → 시드를 마이그레이션에 포함(§3-④-3).

### H. `@PostConstruct` 함정이 이번 변경으로 되살아날 뻔했다 — **[확인]**
`device/*` 는 retain=true 라 [F2] **구독 즉시 3건이 배달되고 그 콜백이 DB 를 쓴다.** `MqttClientManager.java:42-61` 이 기록한 싱글톤 락 경쟁과 정확히 같은 조건이다. 현재 코드가 `ApplicationReadyEvent` 를 쓰므로 [F9] 안전하지만, **이 티켓이 그 제약의 새로운 이해당사자가 된다.** → 구독 시점을 건드리지 않고, 그 이유를 코드 주석에 남긴다.

### I. retained 는 "최신" 을 보장하지 않는다 — **[확인]**
`device/*` 에는 LWT 가 없다 [F12 — `status/connection` 상수 자체가 HW 에 없다]. RPi 가 죽어도 마지막 `ON` 이 브로커에 남아 **죽은 값이 최신값처럼 보인다.** `MqttTopics.java:62-67` 이 telemetry 에서 똑같은 위험을 이미 기록했고, 거기서는 시계 왜곡 때문에 `measuredAt` 기준 stale 판정도 무력하다고 결론냈다. → **우리가 `updated_at` 을 직접 찍으므로 기기 시계와 무관하다.** 그 값을 응답에 노출해 FE 가 판단하게 한다(§3-③). 임계값 기반 stale 판정은 이 티켓 범위 밖.

### J. `commands/device/water` 는 있는데 `WATER_PUMP` ENUM 이 없다 — **[확인]**
`MqttTopics.java:153-155` 가 물펌프 수동 제어 토픽을 이미 정의했고, `:144-145` 는 *"호출부는 `actuator.type` 을 런타임에 보고 셋 중 하나를 고른다"* 고 못 박았다. 그런데 `actuator.type` 에 물펌프가 없다 [F4]. **이 티켓 이전부터 존재하던 모순**이며, `WATER_PUMP` 신설의 근거를 강화한다(§7-D1).

### K. `FEEDER` 를 내가 채우면 -195 와 논리 충돌이 난다 — **[확인]**
`status/feeder` 는 구독만 돼 있고 핸들러가 없다 [F8]. 조회 API 가 `FEEDER` 를 내려야 하므로 "겸사겸사 핸들러를 붙이자" 는 유혹이 있지만, **그 토픽은 -195 소유다.** → 나는 `FEEDER` 행을 **읽기만** 한다. -195 가 채우기 전까지 `UNKNOWN` 이고, 그건 사실이다.

---

## 6. 하지 않을 것 (범위 경계)

- `status/feeder` 핸들러 (-195 소유) · `commandResult` 핸들러 (-195 소유)
- `state` · `status/connection` · `ack` 구독 배선 (§5-C — 발행자가 없다)
- `config/runtime` ↔ `control/config` 불일치 수정 (§5-D — 별도 티켓)
- 수동 제어 `POST /commands` · `actuator_event` 기록 · stale 임계 판정
- FE 구현 — 이 티켓은 BE 다. 다만 §7-D3 은 FE 계약이라 결정이 필요하다
- **커밋·푸시 금지** (지시)

---

## 7. 결정 필요

| # | 항목 | 내 권고 | 근거 |
|---|---|---|---|
| **D1** | `actuator.type` 에 **`WATER_PUMP` 추가** 여부 | **추가한다** | ERD 문서는 `REFILL_PUMP` 를 "보충펌프 BE 미추적=엣지 자율제어" 로 제거했으나 **"[열린 충돌]" 딱지가 붙어 있다** [F17]. 이제 **HW 가 실제로 상태를 발행한다는 새 증거**가 있고 [F1,F2], `commands/device/water` 도 이미 계약에 있다 [§5-J]. 추가하지 않으면 구독한 토픽의 payload 를 버려야 하는데, 그건 ACL 요청에 쓰지 않을 토픽을 끼워 넣는 셈이다. **단 `REFILL_PUMP`(보충펌프)와 `WATER_PUMP`(순환펌프)가 같은 장치인지 HW 확인 필요** [추정] |
| **D2** | ACL 거부 시 브로커 동작 — **SUBACK 0 인가 실패 코드인가** | **레포 실측(SUBACK 0)을 따랐다** | 세 파일의 실측 기록 vs 전달 전제가 충돌 [§5-B]. 설계는 어느 쪽이어도 성립하지만, **틀린 쪽을 믿으면 대응책이 헛돈다.** 로컬 왕복 테스트 때 `getGrantedQos()` 를 찍어 실측으로 종결하겠다 |
| **D3** | FE 히터 타일 — **`UNKNOWN` 회색 표시 vs 타일 제거** | **회색 표시 유지** | HW 가 히터를 제어하지 않는다 [F3]. 제거가 더 정직하지만 4칸 그리드가 3칸이 되어 레이아웃 변경이 따른다. 물펌프를 4번째로 넣는 안도 있으나 FE 아이콘·문구가 필요하다. **FE 세션 결정 사항** |
| ~~**D4**~~ | ~~-195 가 `actuator` 테이블을 ALTER 하는지~~ | **자체 해소 — §9 참조** | 8개 워크트리 전수 조사 결과 `actuator` 를 건드리는 미머지 마이그레이션이 **0건**. 다만 시점 스냅샷이다 |

---

## 8. 다음 단계

1. §7 D1~D4 관제탑 판단 수령
2. 승인 후 구현 — 마이그레이션 → 엔티티/리포지토리 → `ActuatorStateService` → `MqttClientManager` 4 hunk → 조회 API → 테스트 → ACL
3. `setup-local-broker.sh` 로 로컬 왕복 검증 (D2 실측 포함)
4. 결과를 이 문서 §세 줄 요약에 갱신

---

## 9. D4 자체 해소 — 워크트리 8개 전수 조사 (2026-08-02) — [확인]

`actuator` 테이블을 동시에 `ALTER` 하는 브랜치가 있는지 직접 대조했다. 컨테이너를 쓰지 않는 조사다.

| 워크트리 | 미머지 마이그레이션 | 대상 테이블 |
|---|---|---|
| alert-query-189 | `V20260802_189__alert_read.sql` | `CREATE TABLE alert_read` |
| alert-setting-190 | `V20260802_190__user_notification_setting.sql` | `CREATE TABLE user_notification_setting` (**이후 `d430b46` 로 머지됨**) |
| graph-query-228 | `V20260802_228__sensor_reading_received_at_index.sql` | `ALTER TABLE sensor_reading` |
| tank-setting-191 | `V20260802_229__tank_setting_split_auto_control.sql` | `ALTER TABLE tank_setting` |
| device-offline-193 · feeder-195 · salinity-232 | 없음 | — |

**`actuator` 를 건드리는 것은 0건이다.** `V20260802_229` 파일에 `actuator` 문자열이 있으나 25행 **주석 안의 영어 문장**이고 DDL 대상은 `tank_setting` 이다. → **덩어리 ④ 마이그레이션을 이 브랜치에서 진행해도 규칙 ①(동일 테이블 동시 ALTER) 위반이 아니다.**

> ⚠️ **시점 스냅샷이다.** 8세션이 동시에 도는 중이라 지금 이후에 누가 `actuator` 마이그레이션을 만들 수 있다. 커밋 직전에 한 번 더 확인한다.

### 부수 확인 — -195(급여)는 아직 착수 전이다 — [확인]

`feeder-S15P11E205-195` 워크트리는 **작업 트리가 깨끗하고, `origin/develop..HEAD` 커밋이 0건이며, HEAD(`1890459`)가 develop 보다 뒤처져 있다.** 즉 `MqttClientManager` 를 고친 코드가 **아직 존재하지 않는다.**

→ 충돌은 "이미 있는 것을 피하는" 문제가 아니라 **순서 문제**다. **내가 먼저 머지되면 -195 가 내 4 hunk 위에 얹으면 된다.** 관제탑이 순서를 정해 주는 편이 양쪽 재작업을 줄인다. 어느 쪽이든 §3-① 의 4 hunk 최소화는 그대로 유효하다.

---

## 10. `d430b46`(-190 사용자 알림 설정) 영향 조사 — [확인]

`git diff --stat d0308bc..origin/develop` 실측 = **16 파일 변경**(관제탑 공지의 5개는 그중 *수정*된 것이고, 신규 파일이 11개 더 있다).

| 확인 항목 | 결과 |
|---|---|
| `mqtt` 패키지(main·test) 변경 | **0건** → §3-① 의 4 hunk 계획과 `MqttTopicsTest` 카운트 변경 전제가 그대로 유효 |
| 새 마이그레이션이 건드리는 테이블 | `CREATE TABLE user_notification_setting` 하나 → **`actuator` 무관**, §9 결론 유지 |
| 내 설계가 -190 의 변경 파일을 쓰는가 | **쓰지 않는다.** `AlertNotifier`·`PushType`·`PushTokenRepository`·`OnboardingService`·`AlertNotifierTest` 중 내 범위에 든 것이 없다. 특히 `AlertNotifier` 의 시그니처 변경(설정 필터·조인 조회)은 **`alert`→`notification` 경로의 일이고, 이 티켓은 알림을 발송하지 않는다** |
| 파일명 규칙 | `V20260802_190__user_notification_setting.sql` — 새 규칙 준수. 내 계획 파일명도 `V20260802_231__` 로 이미 정정 |

**→ 되돌릴 설계 없음.** 리베이스는 지시대로 구현·커밋 후에 한다.

### 부수 — 설계 문서 위치를 팀 관행에 맞췄다

-190 이 설계 문서를 `docs/S15P11E205-190-notification-settings-design.md` 로 머지했다. 이 문서도 `docs/superpowers/specs/2026-08-02-...` → **`docs/S15P11E205-231-actuator-status-design.md`** 로 옮겼다. 아직 커밋 전이라 개명만으로 끝났다.

---

## 11. `/tmp/e205/runtest.sh` 검토 (2026-08-02) — 반박 시도

락 설계 자체는 맞다. `flock -w 3600` + `bash -c '...' _ "$@"` 인자 전달도 정상이고, `rc=$?` → `exit $rc` 로 종료코드도 보존된다. 다만 두 가지를 보고한다.

### ① 🔴 `pkill -f GradleDaemon` 이 **락 바깥까지 죽인다** — [확인]

```
pkill -f GradleDaemon 2>/dev/null; sleep 2
```

`pkill -f` 는 **호스트 전체**에서 이름이 맞는 프로세스를 죽인다. 그런데 락이 직렬화하는 것은 **이 스크립트를 통과한 test 실행끼리**뿐이다. `compileJava`·`compileTestJava` 는 컨테이너를 안 띄운다는 이유로 **락 없이 자유롭게 돌도록 허용돼 있다**(관제탑 공지 2-둘째). 즉 A 세션이 락을 잡고 pkill 하는 순간, 락 밖에서 컴파일 중이던 B·C 세션의 데몬이 같이 죽는다.

증상은 B 쪽에서 `Gradle build daemon disappeared unexpectedly` 로 나타나는데, **B 는 자기가 아무 잘못도 안 했으므로 원인을 자기 코드에서 찾는다.** 8세션 동시라 재현·추적이 매우 어렵다.

- **완화(스크립트 수정 없이)** — 컴파일 확인도 `runtest.sh` 처럼 락을 거치거나, 최소한 "누가 테스트 중이면 컴파일도 피한다" 를 규칙에 넣는다.
- **근본 수정 제안** — `pkill -f GradleDaemon` 대신 `./gradlew --stop` 을 쓴다. 그건 **자기 GRADLE_USER_HOME 의 데몬만** 정리하므로 남의 것을 건드리지 않는다. 다만 세션들이 `GRADLE_USER_HOME` 을 공유하면 효과가 같아지므로, 그 경우엔 ①의 규칙 완화가 필요하다. **[추정 — 세션별 GRADLE_USER_HOME 설정을 확인하지 못했다.]**

### ② 락 타임아웃과 테스트 실패가 **구분되지 않는다** — [확인]

`flock -w 3600` 이 만료되면 flock 이 **아무것도 실행하지 않고 종료코드 1** 을 낸다. 테스트가 깨졌을 때도 종료코드 1 이다. 둘을 가르는 단서는 `[lock] 획득` 줄의 유무뿐인데, 종료코드만 보고 판단하면 **한 시간을 기다리다 못 돌린 것을 "테스트 실패" 로 오보**하게 된다.

→ 나는 `runtest.sh` 출력에서 **`[lock] 획득` 줄을 반드시 확인한 뒤에만** 테스트 결과를 보고한다. 그 줄이 없으면 "대기 상한 초과, 미실행" 으로 보고한다.

---

## 12. `9befd0f`(-189 알림 조회) 영향 조사 — **설계 오류 1건 발견·수정** (2026-08-02)

### ① 🔴 내 설계의 인가 서술이 틀렸다 — [확인]

이전 판 §3-③ 은 *"인가는 필터 체인에 맡긴다 · `PUBLIC_PATHS` 에 추가하지 않는다(보호 대상)"* 였다. **틀렸다.**

`SecurityConfig` 의 `PUBLIC_PATHS` 에 **`"/api/v1/tanks/**"` 가 이미 들어 있다** — *"임시: 사용자 인증(-58) 구현 전까지 개방"*. 즉 `GET /api/v1/tanks/{tankId}/actuators` 는 **아무 검사 없이 통과한다.** 체인이 지켜준다고 쓴 것은 사실과 반대다.

**원인** — `SensorQueryController` 에 인가 코드가 없는 것을 보고 "체인이 처리하므로 생략" 이라고 읽었다(F15). 실제로는 **그 경로도 똑같이 개방돼 있어서 검사가 아예 없는 것**이었다. **코드의 부재를 위임의 증거로 오독했다.** 관행을 따를 때는 "왜 없는지" 까지 확인해야 한다는 교훈이다.

**수정** — -189 가 세운 관행을 채택한다: `@RequestHeader("X-User-Id") Long userId` + `TankAccessGuard.verifyMember(tankId, userId)`. 404/403 을 가르는 이유는 `TankAccessGuard` javadoc 에 있다 — 합치면 앱이 어느 쪽인지 몰라 무한 재시도에 빠진다.

> 📌 `SensorQueryController` 도 같은 구멍이 있다(개방 + 검사 없음). **내 티켓 범위 밖이라 고치지 않지만 별도 티켓이 필요하다** — 지금 코드베이스는 알림만 지켜지고 센서·액추에이터는 안 지켜지는 비대칭 상태다.

### ② `TankAccessGuard` 의 위치가 어색하다 — [확인 / 판단]

`com.smartfishtank.alert.service.TankAccessGuard` 인데 하는 일은 **어항 권한 검사**라 alert 전용이 아니다. 내 `actuator` 패키지가 쓰면 `actuator → alert` 의존이 생긴다.

**판단: 그대로 쓴다.** 방금 머지된 파일을 옮기면 그 위에 쌓고 있는 다른 브랜치가 깨진다. 404/403 의미가 한 곳에 모여 있는 이점이 패키지 이름의 어색함보다 크다. **`common` 으로 옮기는 것은 별도 티켓으로 제안한다** — 쓰는 곳이 셋 이상 되면 그때가 적기다.

### ③ 그 외 — 겹침 없음 — [확인]

| 확인 항목 | 결과 |
|---|---|
| `SecurityConfig` 충돌 | **없다.** -189 는 `"/api/v1/alerts"`·`"/api/v1/alerts/**"` 두 줄을 추가했고, 나는 이 배열을 **건드리지 않는다** |
| `mqtt` 패키지(main·test) | **무변경.** §3-① 4 hunk 계획과 `CONTRACT_TOPIC_COUNT` 전제 유효 |
| 새 마이그레이션 대상 | `CREATE TABLE alert_read` 하나 → **`actuator` 무관**, §9 결론 유지 |
| `AlertMessageFactory` 시그니처 변경 | **내 범위 밖.** 이 티켓은 알림을 만들지도 보내지도 않는다 |
| `GlobalExceptionHandler` 404 추가 | **이득만 있다.** 없는 경로가 500 대신 404 가 되므로 내 엔드포인트 오타를 FE 가 구분할 수 있다 |

### ④ 설계 문서 위치 — 팀 관행이 갈렸다 — [확인]

-190 은 `docs/S15P11E205-190-notification-settings-design.md`, -189 는 `docs/api-spec/alert-query-design-S15P11E205-189.md` 로 넣었다. **규칙이 없다.** 내 문서는 -190 쪽에 맞춰 둔 상태이고, 더 옮기지 않는다 — 어느 쪽이든 틀리지 않고 이동 자체가 리뷰 잡음이다. 관제탑이 하나로 정해 주면 그때 맞춘다.

---

## 13. 🔴 배선 지점 (S15P11E205-195 머지 후 통합 담당이 붙일 것)

`MqttClientManager` 는 -195 소유라 **이 브랜치는 그 파일을 건드리지 않았다.** 핸들러는 완성돼 있고
호출자만 없다. 아래 두 곳을 붙이면 즉시 동작한다.

### ① 구독 목록 — `MqttClientManager.connectComplete()` 의 `for` 문 토픽 목록

`ActuatorTopics.deviceStateTopics()` 가 돌려주는 3개를 추가한다. **구독 QoS 는 1** 이다
(0 으로 내리면 브로커가 조용히 다운그레이드한다).

```
smartfishtank/e205/device/cooler
smartfishtank/e205/device/air
smartfishtank/e205/device/water-pump
```

### ② 분기 — `MqttClientManager.messageArrived()` 의 `else if` 사슬 끝

```java
} else if (ActuatorTopics.isDeviceState(topic)) {
    actuatorStateService.handle(topic, payload);
}
```

필드 한 줄(`private final ActuatorStateService actuatorStateService;`)과 생성자 파라미터 한 개가
같이 필요하다. **토픽 3개를 `else if` 3개로 펼치지 말 것** — 재적용할 텍스트가 커져 충돌 해소가 어려워진다.

### 붙일 때 지켜야 할 것

- **구독 시점을 `@PostConstruct` 로 옮기지 마라.** 이 토픽들은 `retain=true` 라 구독하는 순간
  3건이 즉시 배달되고 그 콜백이 DB 를 쓴다. 컨텍스트 refresh 중이면 `transactionManager`
  싱글톤 락을 두고 main 스레드와 경쟁한다. 현재의 `ApplicationReadyEvent` 가 그 방어다.
- **`ActuatorTopics` 를 `MqttTopics` 로 옮기는 것은 배선과 같이 하면 된다.** 호출부는 위 두 곳뿐이고,
  옮기면 `MqttTopicsTest.CONTRACT_TOPIC_COUNT` 를 `15 → 18` 로 올리고 리터럴 대조 3줄을 추가해야 한다.
  옮기지 않아도 기능은 완전하다.
- **EC2 에서는 아직 메시지가 오지 않는다.** aclfile 에 `backend_e205` 의 `device/*` 읽기 권한이
  없다. 배선을 붙여도 운영에서는 조용히 무반응이며, 그것은 코드 문제가 아니다(§3-⑤).

---

## 14. 구현 완료 기록 (2026-08-02)

### 만든 것 — 전부 이 세션 소유 범위 안

| 파일 | 역할 |
|---|---|
| `db/migration/V20260802_231__actuator_water_pump_and_seed.sql` | `WATER_PUMP` ENUM · `uq_actuator_tank_type` · tank 1 시드 5행 |
| `actuator/entity/ActuatorType.java` · `ActuatorState.java` · `Actuator.java` | 도메인. `applyState` 가 "같은 값이면 갱신 안 함" 규칙을 담는다 |
| `actuator/repository/ActuatorRepository.java` | `findByTankIdAndType` · `findByTankId` |
| `actuator/mqtt/ActuatorTopics.java` | 토픽 리터럴 3개 · `resolve` · `isDeviceState` |
| `actuator/dto/DeviceStatePayload.java` · `ActuatorStatusItem.java` · `ActuatorStatusResponse.java` | 수신 payload · 응답 |
| `actuator/service/ActuatorStateService.java` | MQTT 수신 → 행 갱신. **배선 지점 문서가 이 클래스 javadoc 에도 있다** |
| `actuator/service/ActuatorQueryService.java` | 고정 길이·고정 순서 응답 + `TankAccessGuard` |
| `actuator/controller/ActuatorQueryController.java` | `GET /api/v1/tanks/{tankId}/actuators` |
| `infra/mosquitto/acl` | backend 읽기 3줄(🔴 EC2 요청 필요) + raspi 쓰기 3줄(로컬 사본 보정) |

**남의 파일은 하나도 건드리지 않았다** — `MqttClientManager` · `MqttTopics` · `MqttTopicsTest` ·
`SecurityConfig` 모두 무변경.

### 검증 결과 — [확인]

```
compileJava      exit 0
compileTestJava  exit 0
/tmp/e205/runtest.sh --tests 'com.smartfishtank.actuator.*'
  [lock] 획득 — 12:08:02 … [lock] 해제 12:08:18 — 종료코드 0
  ActuatorTopicsTest        tests=4 failures=0 errors=0
  ActuatorStateServiceTest  tests=8 failures=0 errors=0
  ActuatorQueryServiceTest  tests=6 failures=0 errors=0
```

`[lock] 획득` 줄을 확인했으므로 대기 상한 초과가 아니라 실제 실행이다(§11-②).

### 구현 중 잡은 버그 — [확인]

**`Map.of(...)` 의 `containsKey(null)`·`get(null)` 은 NPE 를 던진다.** `HashMap` 과 달리
`false`/`null` 을 돌려주지 않는다. `ActuatorTopics.resolve(null)` 이 그대로 터졌을 것이고,
그 NPE 는 **Paho 콜백 밖으로 나가 연결을 끊는다** — 증상은 이 프로젝트가 가장 두려워하는
"조용히 멈춤" 이다. 테스트를 쓰다 발견해 두 메서드에 null 검사를 넣었다.

### 설계에서 바뀐 것

**`ActuatorStateService.handle` 에 `@Transactional` 을 붙이지 않기로 했다.** 설계 §3-② 에서는
"단일 행 UPDATE 라 rollback-only 함정이 성립하지 않는다" 고 [추정] 했는데, 굳이 붙일 이유가
없다는 쪽이 더 맞다 — `SimpleJpaRepository.save` 자체가 트랜잭션이고 이 메서드는 행 하나만
건드리므로 더 넓은 원자성이 필요 없다. 안 붙이면 `TelemetryService` 가 기록한 함정을
아예 만나지 않는다. 판단 근거를 코드 주석에 남겼다.

### 아직 안 한 것

- **로컬 `mqtt-local` 왕복 검증** — 브로커 재기동이 필요한데(ACL 은 컨테이너 기동 시 복사된다)
  1883 을 다른 세션과 공유하므로 순서 조율이 필요하다. §4 의 retain 정리 절차를 반드시 지킬 것.
- **커밋** — 지시대로 하지 않았다. 커밋 직전에 인자 없이 전체 테스트 1회 +
  `actuator` 마이그레이션 중복 여부 재확인이 필요하다.

---

## 15. 엔티티 소유권 이관 계획 (MR 56 머지 후 실행) — 2026-08-02

관제탑 배정 정정: **`actuator` 테이블의 JPA 엔티티는 S15P11E205-195 의 `control` 패키지가 소유한다.**
급여기가 액추에이터의 한 종류라 "actuator 전부 = 231" 과 "feeder 전부 = 195" 가 겹친 결과다.
같은 테이블에 엔티티가 두 벌이면 컴파일은 되지만 스키마 해석이 갈라진다.

**지금은 실행하지 않는다** — `origin/develop` 에 `control` 패키지가 아직 없어 지우면 컴파일이 깨진다.

### 사전 대조 결과 — 교체가 기계적이다 [확인]

`origin/be-feature/S15P11E205-195-feeder-command` 를 직접 열어 확인했다.

| 항목 | -195 `control.entity` | 내 `actuator.entity` | 교체 영향 |
|---|---|---|---|
| `Actuator` 컬럼 매핑 | 8개 전부 동일(`actuator_id`~`updated_at`) | 동일 | 없음 |
| `@AllArgsConstructor` 인자 순서 | `actuatorId, tankId, type, name, currentState, feedGPerSec, createdAt, updatedAt` | **동일** | **테스트 생성자 그대로 컴파일된다** |
| 상태 변경 메서드 | `changeState(next, now)` — 같은 값이면 `false` | `applyState(newState, now)` | **호출부 이름만 바꾸면 된다.** 의미가 같다 |
| 내가 쓰는 getter | `getType` · `getCurrentState` · `getUpdatedAt` 전부 있음 | 동일 | 없음 |
| `ActuatorState` | `ON, OFF, UNKNOWN` | 동일 + `parse(String)` | 🔴 **`parse` 가 없다** — 아래 참조 |
| `ActuatorType` | `HEATER, COOLING_FAN, AIR_PUMP, FEEDER` | + `WATER_PUMP` | 🔴 **추가 필요(승인받음)** |

### 실행 순서 (관제탑 신호 후)

1. `git rebase origin/develop`
2. **삭제** — `actuator/entity/Actuator.java` · `ActuatorState.java` · `ActuatorType.java`
3. **import 교체** — `com.smartfishtank.control.entity.*` 로. 대상은 리포지토리·두 서비스·DTO 2개·테스트 3개
4. `applyState(...)` → `changeState(...)` 로 호출 변경 (`ActuatorStateService` 1곳, 테스트 간접)
5. **`control/entity/ActuatorType` 에 `WATER_PUMP` 추가** — 남의 파일이지만 승인받았다. 주석 필수
6. `ActuatorState.parse` 의 갈 곳 결정 — 아래
7. `/tmp/e205/runtest.sh` **인자 없이 전체 1회**

### 🔴 `WATER_PUMP` 는 선택이 아니라 필수다 — [확인]

내 마이그레이션이 DB ENUM 에 `WATER_PUMP` 를 넣고 그 값으로 한 행을 시드한다.
그 상태에서 -195 의 `ActuatorType`(4값)으로 `findByTankId` 를 하면
Hibernate 가 `@Enumerated(STRING)` 을 역매핑하다 **`IllegalArgumentException: No enum constant`** 로 터진다.
조회 API 전체가 500 이 되고, MQTT 수신도 타입 해석에서 막힌다.
즉 5번을 빠뜨리면 **기능이 안 되는 정도가 아니라 엔드포인트가 죽는다.**

### `ActuatorState.parse` 를 남의 enum 에 넣지 않는다

`"ON"`/`"OFF"` 문자열 해석은 **MQTT payload 계약**이지 enum 의 일반 성질이 아니다.
남의 파일에는 `WATER_PUMP` 한 줄만 더하고(승인 범위), 파싱은 내 패키지에 남긴다 —
`ActuatorStateService` 의 private 메서드 또는 `actuator/mqtt/DeviceStateParser`.
대소문자·공백 허용과 "`UNKNOWN` 문자열은 거부" 규칙이 함께 가야 한다(회귀 테스트 존재).

### 리포지토리 — 이름 충돌을 피한다

-195 에 `control.repository.ActuatorRepository` 가 이미 있고 `findByTankIdAndType` 을 가진다.
내 것에는 조회 API 용 `findByTankId` 가 추가로 있다.

**권고 — 내 리포지토리를 `ActuatorStatusRepository` 로 개명해 내 패키지에 남긴다.**
같은 엔티티에 Spring Data 인터페이스가 둘인 것은 정상이고, 이렇게 하면 **남의 파일을 한 줄도
건드리지 않는다.** 대안(그쪽에 `findByTankId` 한 줄 추가)은 더 단순하지만 남의 파일 수정이라
별도 승인이 필요하다. 관제탑이 후자를 원하면 교체는 1분이다.

### 마이그레이션 충돌 — 없다 [확인]

관제탑 우려("둘 다 UNIQUE 를 추가한다")는 **대상 테이블이 다르다.**

| | 대상 | 내용 |
|---|---|---|
| 내 `V20260802_231` | **`actuator`** | `ADD UNIQUE KEY uq_actuator_tank_type (tank_id, type)` |
| -195 `V20260802_195` | **`actuator_event`** | `ADD CONSTRAINT uq_event_cause UNIQUE (actuator_id, cause_ref)` |

이름도 테이블도 겹치지 않으므로 `ADD UNIQUE` 가 중복으로 실패할 경우 자체가 없다.
(참고 — MySQL 은 `ADD UNIQUE KEY ... IF NOT EXISTS` 를 지원하지 않는다. 같은 **이름**의 키가
이미 있으면 error 1061 로 실패하므로, 나중에 누가 같은 이름을 쓰면 그때는 실제 문제가 된다.)

**시드 순서도 안전하다** — 어느 쪽이 먼저 적용되어도 결과가 5행으로 같다.

- 231 → 195 : 내 5행(FEEDER 포함) 삽입 → 195 의 `NOT EXISTS` 가 걸려 건너뜀
- 195 → 231 : FEEDER 1행 삽입(이때 유니크 없음, 중복도 없음) → 내 `ADD UNIQUE` 성공 →
  내 INSERT 의 FEEDER 는 유니크에 걸려 `ON DUPLICATE KEY UPDATE actuator_id = actuator_id` 로 **no-op**

두 번째 순서에서 **-195 가 의도적으로 넣은 `feed_g_per_sec = NULL` 이 보존된다.**
내 관용구가 no-op 이라 덮어쓰지 않기 때문이다 — 그쪽 주석의 "임의값을 넣으면 근거 있는 값처럼
굳어진다" 는 판단이 유지된다.
