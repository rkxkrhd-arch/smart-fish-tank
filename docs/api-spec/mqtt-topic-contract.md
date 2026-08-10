# MQTT 토픽 계약 (SmartFishTank) — 계약 v2.0

> **정본(source of truth) = EC2 `smart-fish-mosquitto` 브로커의 `aclfile`(HW 팀 소유).**
> 문서·코드가 브로커 ACL과 다르면 **브로커 ACL이 이긴다.**
>
> ⚠️ **지금 정본과 이 문서는 어긋나 있다.**
> | | 상태 | 기준일 |
> |---|---|---|
> | EC2 `aclfile` (정본) | 계약 **v1** — 토픽 4종 + Jetson 2종 | 2026-07-24 |
> | 이 문서 · `infra/mosquitto/acl` | 계약 **v2.0 선반영** | 2026-07-29 |
>
> HW 에 ACL 갱신을 요청해 둔 상태다. 갱신 전까지 **v2.0 신규 토픽은 로컬 `mqtt-local` 에서만 통하고 EC2 에서는 조용히 버려진다.**
> EC2 aclfile 은 HW 팀 소유다 — 직접 수정하지 않는다.

## 브로커
- **실서버:** `i15e205.p.ssafy.io:1883` (HW 운영), `allow_anonymous false` + ACL 강제.
- **로컬:** `infra/mosquitto/` 로 재현 (`./setup-local-broker.sh` → 컨테이너 `mqtt-local`).
- **프론트 WSS 리스너 필요 여부 확인 중** — 1883 TCP 만으로는 브라우저에서 접속할 수 없다.

## 계정
| 계정 | 주체 | 비고 |
|---|---|---|
| `backend_e205` | Spring Boot 백엔드 | |
| `raspi_e205` | **Pico 2 WH** (센서·급여기) | 기기는 라즈베리파이가 아니다. 계정명·`deviceId` 만 옛 이름 유지 |
| `jetson_e205` | Jetson (AI) | |
| `frontend_e205_ro` | 프론트엔드 (WSS 실시간) | **읽기 전용. EC2 에 아직 없음 — 생성 요청 대기** |

## 토픽 — 전부 `smartfishtank/e205/…` 접두어 (**full namespace 필수**)

### Pico → 백엔드 (백엔드가 구독)
| 토픽 | QoS | retain | 프론트 공유 | EC2 ACL | 용도 |
|---|:---:|:---:|:---:|:---:|---|
| `smartfishtank/e205/telemetry` | **1** ⚠️ | **✓** ⚠️ | O | ✅ 있음 | 센서값. **QoS 1 · retain=true 확정** (07-31). 코드·와이어 양쪽 검증 완료. DUP 재전송이 없어 QoS 를 낮출 실익이 없어 **재요청하지 않는다** |
| `smartfishtank/e205/state` | 1 | ✓ | O | ❌ 대기 | 출력·기능·자동제어 상태 |
| `smartfishtank/e205/status/connection` | 1 | ✓ | O | ❌ 대기 | Pico ONLINE/OFFLINE, **LWT**(후순위) |
| `smartfishtank/e205/status/feeder` | 1 | ✓ | O | ✅ 있음 | 🔴 **죽은 토픽. 구독하지 마라** — 펌웨어 `topics.py` 에서 `FEEDER_STATUS` 가 삭제됐고 BE 구독도 제거됐다(`S15P11E205-257`). 브로커에 남은 `dryRun:true`·`pca9685Connected:false` 는 **이전 펌웨어 retained 잔재**다 |
| `smartfishtank/e205/ack` | 1 | ✗ | X | ❌ 대기 | 일반 명령·설정 처리 결과 |
| `smartfishtank/e205/commands/result` | 1 | ✗ | X | ✅ 있음 | 급여 명령 최종 결과 |

### 백엔드 → Pico (백엔드가 발행)
| 토픽 | QoS | retain | EC2 ACL | 용도 |
|---|:---:|:---:|:---:|---|
| `smartfishtank/e205/commands/feeder` | 1 | ✗ | ✅ 있음 | 수동·테스트 급여 |
| `smartfishtank/e205/commands/device/air` | 1 | ✗ | ❌ 대기 | 에어펌프 수동 제어 |
| `smartfishtank/e205/commands/device/water` | 1 | ✗ | ❌ 대기 | 물펌프 수동 제어 |
| `smartfishtank/e205/commands/device/cooler` | 1 | ✗ | ❌ 대기 | 쿨러 수동 제어 |
| `smartfishtank/e205/commands/emergency-stop` | 1 | ✗ | ❌ 대기 | 전체 출력 긴급정지·해제 |
| `smartfishtank/e205/config/feeder/schedules` | 1 | ✓ | ✅ 있음 | 급여 예약 **전체 목록** |
| `smartfishtank/e205/control/config` | 1 | ✓ | ✅ 있음 | 자동제어 ON/OFF + 자동급여 ON/OFF. **옛 이름 `config/runtime`** (`S15P11E205-246` 개명, 펌웨어 `topics.py` 가 정본). 🔴 **임계값은 보내지 않는다** — 아래 [자동제어 분담](#자동제어-분담) |

- ACL 은 `commands/device/#` 와일드카드 한 줄로 3종을 커버한다. **단 `#` 는 ACL 전용 표현이다 — 발행은 언제나 구체 토픽으로 한다.**
- **히터는 제거됐다.** 수동 제어 대상은 air / water / cooler 3종.

### Jetson → 백엔드
| 토픽 | QoS | retain | EC2 ACL | 용도 |
|---|:---:|:---:|:---:|---|
| `smartfishtank/e205/ai` | ? | ? | ✅ 있음 | AI 분석 결과 |
| `smartfishtank/e205/heartbeat` | ? | ? | ✅ 있음 | Jetson 하트비트 |

## 사용하지 않기로 한 토픽 (계약 v2.0, 사용자 결정)

`snapshot` · `alerts/active` · `event` · `config/calibration` — **ACL 에 넣지 않는다.**

| 토픽 | 대신 무엇을 쓰나 |
|---|---|
| `snapshot` | 센서 이력이 DB 에 있으므로 불필요 |
| `alerts/active` · `event` | 경고 판단을 **백엔드가 어종 기준(`marine_species`)으로** 하고 `alert` 테이블에 저장 |
| `config/calibration` | 보정은 HW 가 자체 처리 (확답 받음) |

> 코드에 미리 넣어두지 말 것. ACL 에 없는 토픽은 조용히 실패하고, 코드에 있으면 누군가 쓴다.

## 자동제어 분담

**HW 주도.** 백엔드는 `control/config` 로 **자동제어 ON/OFF 만** 내려보내고, 판정과 제어는 HW 가 한다.

🔴 **임계값을 보내지 않는다.** 예전 서술("어종별 임계값을 내려보낸다")은 틀렸다 —
임계값은 펌웨어 로컬 상수이고 그것이 의도된 설계다. `control_config.py` 원문:

> Thresholds remain local firmware constants so a malformed message cannot change safety limits.

잘못된 메시지 하나가 안전 한계를 못 바꾸게 하려는 것이다. 임계값을 보내면 모르는 키로
취급돼 **메시지 전체가 폐기된다.**

### 페이로드 — 두 어휘를 모두 받는다 (`control_config.py:150` 실측)

```python
CONTROL_KEYS = ("temperature","ph","ammonia","waterLevel","feeder")   # 센서 어휘(legacy)
PAYLOAD_KEYS = ("water","cooler","air","feeder")                      # 장치 어휘
supported    = set(CONTROL_KEYS) | set(PAYLOAD_KEYS)
```

🔴 **거부되는 것은 "섞는 것" 뿐이다** — 한 페이로드에 `cooler` 와 `temperature` 를 같이 넣으면
`"device and legacy auto-control keys cannot be mixed"` 로 `ValueError` 다.
부분 발행은 지원된다 — `{"feeder": true}` 단독도 유효하고 기기가 병합해 플래시에 저장한다.

### 발행자가 둘이다 (`S15P11E205-257`)

| 발행자 | 페이로드 | 계기 |
|---|---|---|
| `TankSettingPublisher` | `{"autoControl":{temperature,ph,ammonia,waterLevel}}` | `PUT /tanks/{id}/devices` · `/settings` |
| `FeedingSchedulePublisher` | `{"feeder": true\|false}` | `PUT /tanks/{id}/feeding` |

둘 다 `retain=true` 로 같은 토픽에 쓴다. 각 메시지는 독립 파싱되므로 동작하지만
**retained 값은 나중 발행 것이라 부분 상태다.**

⚠️ 펌웨어 기본값이 **전부 켜짐**이다(`control_config.py:44-53`
`"Hardware integration default: every supported policy is enabled"`).
예전 "Safe first boot — 전부 꺼짐" 서술은 낡았다.

⚠️ 발행 스위치 `MQTT_CONTROL_CONFIG_ENABLED` 가 `false` 면 저장은 되고 발행만 생략된다.
EC2 는 2026-08-05 에 `true` 로 켰고 실브로커 ACL 에 `backend_e205` 의
`control/config` write 가 있는 것을 직접 확인했다(거부 0건).


백엔드는 **모니터링·알림** 담당.

## 급여량 단위

**그램으로 발행한다.** 🔴 `S15P11E205-257` 에서 뒤집혔다 — 예전에는 백엔드가 초로 환산해 보냈다.

```
사용자 입력 → tank_setting.feed_amount_g (DB 는 그램)
           → targetGrams 로 그대로 MQTT 발행
           → Pico 가 장치에 저장된 gramsPerSecond 로 ms 를 계산한다
```
- **g↔초 변환은 Pico 담당.** 백엔드는 그램만 넘긴다.
- `actuator.feed_g_per_sec` 와 `FeedAmountConverter` 는 **쓰이지 않는다**(후자는 삭제됐다).
  그 게이트가 계수 미입력을 이유로 수동 급여를 100% 거부하고 있었다.
- 양쪽이 모두 보정하면 사료가 몇 배로 나온다. `config/calibration` 을 쓰지 않는 이유이기도 하다.

### 🔴 targetGrams 상한이 계약에 없다 — 벗어나면 조용히 전량 거부된다

```
API 검증   @DecimalMin("0.01") + @Digits(integer=4, fraction=2)  →  최대 9999.99 g 허용
펌웨어     targetGrams ÷ gramsPerSecond(기본 0.20) → ms, 100~10000ms 강제
           → 기본 보정값 기준 안전 구간은 0.02 g ~ 2.0 g
```

벗어나면 예외가 `scheduler.update()` 밖으로 나가 **항목 하나가 아니라 payload 전체가 거부된다.**
이 토픽에는 ack 축이 없어 백엔드가 실패를 알 방법이 **전혀 없다** — REST 는 200, 기기는 옛 예약 유지다.

## ⚠️ 코드 주의 (BE)

### 1. 항상 절대(full) 문자열
`commands/result`(축약) ≠ `smartfishtank/e205/commands/result`(완전체) — 이 둘은 남남이다.
`MqttTopics` 가 BASE 와 조립해 완전체로만 pub/sub 한다.

### 2. ACL 위반은 감지할 수 없다 — 실측 결과 (2026-07-29)

`mqtt-local`(eclipse-mosquitto 2.1.2)에서 직접 확인한 동작이다.

| | 동작 |
|---|---|
| **발행** | 브로커가 조용히 버린다. PUBACK 은 정상적으로 온다 |
| **구독** | **SUBACK 0 (허가)로 응답하고, 메시지 전달 시점에 조용히 거른다** |

```
foo/bar/baz 구독 시도 → Subscribed (mid: 1): 0      ← 계약에 없는 토픽인데 허가
frontend_e205_ro → commands/result 구독 → SUBACK 0  ← 허가
                                        → 수신 0건   ← 전달 시점에 차단
```

> ❗ **`SUBACK 0x80` 으로 ACL 거부를 감지한다는 서술은 틀렸다.** 이 문서의 옛 판, `infra/mosquitto/README.md`, `MqttClientManager` 주석에 그렇게 적혀 있었으나 실측과 다르다.
> 증상은 **"구독 성공 로그는 찍히는데 메시지가 안 옴"** 하나뿐이다.

**따라서 방어 수단은 둘뿐이다.**
1. `MqttTopicsTest` — 토픽 문자열을 **완전 리터럴**로 고정 (BASE 조합으로 검증하면 같은 재료라 아무것도 못 잡는다)
2. 로컬 `mqtt-local` 왕복 테스트 — 발행 후 **실제로 도착하는지** 확인. ACL 누락을 사전 검출하는 **유일한** 방법

### 3. retain 규칙
- **명령은 `retain=false`** — retain 을 걸면 재접속한 기기가 옛 `{"action":"FEED"}` 를 다시 받아 **유령 급여**가 난다.
- **예약·설정은 `retain=true` + 전체 목록** — 기기가 오프라인이었어도 재접속 시 최신 상태로 복원된다. 증분(diff)을 보내면 놓친 구간이 영영 어긋난다.

### 4. 발행 QoS 를 측정하려면 구독 QoS 를 1 로 줘야 한다

`mosquitto_sub` 의 `%q` 는 **그 구독자에게 전달된 QoS** — 즉 `min(발행, 구독)` 이다.
`-q` 를 생략하면 기본값 0 으로 구독하므로, 발행이 QoS 1 이어도 `qos=0` 으로 보인다.

```bash
mosquitto_sub ... -q 1 -F "qos=%q retain=%r"   # ← -q 1 필수
```

2026-07-30 실측에서 이 함정으로 telemetry 를 "QoS 0 확정" 이라고 한 번 오판했다.

### 5. QoS1 은 중복 수신된다
멱등 처리 필수. **Publish 성공 ≠ 실행 성공** — 최종 판정은 `commands/result` 로만.

## ✅ 급여 계약은 확정됐다 (2026-08-05, HW)

정본은 `smartFishTank_HW/FEEDER_MQTT_CONTRACT.md` 다. 예전 미확정 항목이 어떻게 답을 받았는지
대조해 둔다 — **되묻지 마라.**

| 예전 질문 | 답 |
|---|---|
| `control/config` payload 스키마 | 임계값은 보내지 않는다. 두 어휘를 모두 받고 섞는 것만 거부한다 → [자동제어 분담](#자동제어-분담) |
| `commands/result` 의 `status` 값 집합 | 🔴 `status` 가 아니다. `{"commandId": <문자열>, "success": <boolean>, "reason": <문자열>}` |
| 예약 급여 결과 경로 | 🔴 **오지 않는다.** 결과는 수동 `FEED`·`STOP` 에만 발행된다. 예약 급여에는 확인 축이 없다 |
| 명령 중복 수신 방어 주체 | Pico 가 `commandId` 로 거른다. 중복이면 `reason: COMMAND_ID_ALREADY_PROCESSED` |
| `commandId` 타입 | 🔴 정수가 아니라 **문자열**이다. 지금 `feed-{DB id}` 로 발행한다 |
| `ai` vs `vision` | `ai` 로 확정. 실측 payload 는 `{tankId, detectedAt, activityLevel, abnormalBehavior, model, correlationId}` |

### 🔴 `abnormalBehavior` 는 boolean 이 아니다 (2026-08-05 AI 파트 합의)

```
'LOW'     저활동 — 폐사·질병 의심
'HIGH'    과활동 — 스트레스 의심
'NORMAL'  이상 없음
 null     모른다
```

`ai/` 저장소 코드(`schemas.py` 의 `abnormal_behavior: bool`)는 아직 갱신되지 않았다 —
**코드가 합의를 따라오지 못한 상태이므로 그 코드를 정본으로 삼지 마라.**

## ⚠️ 아직 미확정

- **payload 실물** — `ack` · `state`, telemetry 의 `power[]` · `errors[]` · `connectivity{}`.
  단 이 토픽들은 ACL 에도 없어 지금 쓸 수 없다.
- **retained 예약 재수신 시 지나간 예약 재실행 여부.**
- **수위 접점 두 개의 실측 높이(cm)** — 염도를 이 높이로 역산하는데 우리 임시값(위 16.5 · 아래 12.0)이다.
  접점 **의미**는 확정됐다 — `tankNormal`(GP8)이 위, `tankAbnormal`(GP9)이 아래, `true` 가 물에 닿음.
- **식별자 `e205`**: 팀 코드인지 어항 식별자인지. payload 의 `aquariumId` 도 `"e205"` 라 개념이 겹친다.
  🔴 토픽에 어항 식별자가 없어 **어항이 2대가 되면 마지막 저장이 전체를 덮어쓴다**
  (`config/feeder/schedules`·`control/config` 둘 다).

## 로컬 ACL 재현
`infra/mosquitto/setup-local-broker.sh` 실행 → `acl` + 로컬 더미 비번으로 `mqtt-local` 기동.
계정 4종(`backend_e205`/`raspi_e205`/`jetson_e205`/`frontend_e205_ro`) 생성. 자세한 건 `infra/mosquitto/README.md`.
