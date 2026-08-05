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
>
> 🔴 **위 표의 `2026-07-24 / v1` 은 그 시점의 기록이다. EC2 aclfile 은 그 뒤 갱신되었다** —
> 2026-08-05 에 실브로커 `acl` 을 직접 읽은 결과를 [§EC2 실브로커 ACL 실측](#ec2-실브로커-acl-실측-2026-08-05) 에 남겼다. 아래 토픽 표의 `EC2 ACL` 열보다 그 절이 최신이다.

## EC2 실브로커 ACL 실측 (2026-08-05)

> **출처** — 2026-08-05, EC2 배포서버에서 실브로커가 읽는 aclfile
> `/home/ubuntu/smart-fishtank/mosquitto/config/acl` (HW 스택 소유) 을 **직접 확인**.
> `S15P11E205-257` 의 `MQTT_CONTROL_CONFIG_ENABLED=true` 적용 건을 처리하면서 측정했다.
>
> 🔴 **이 값은 2026-08-05 시점의 스냅샷이다. 지시가 아니다.**
> aclfile 은 HW 팀 소유라 우리 통보 없이 바뀔 수 있다. 켜기 전에는 **다시 읽어라.**

측정 범위는 **`backend_e205` 계정 한 개**다. 다른 계정(`raspi_e205` · `jetson_e205` · `frontend_e205_ro`)의 항목은 이번에 기록하지 않았다.

```
user backend_e205
  topic read  smartfishtank/e205/telemetry
  topic read  smartfishtank/e205/device/cooler
  topic read  smartfishtank/e205/device/air
  topic read  smartfishtank/e205/device/water-pump
  topic write smartfishtank/e205/commands/feeder
  topic write smartfishtank/e205/control/config          ← 있다
  topic write smartfishtank/e205/config/feeder/schedules
  topic read  smartfishtank/e205/commands/result
  topic read  smartfishtank/e205/status/feeder
  topic read  smartfishtank/e205/ai
  topic read  smartfishtank/e205/heartbeat
```

브로커 로그의 **ACL 거부 0건**도 같이 확인했다.

읽어낸 사실 셋:

| | 실측 | 이 문서의 기존 서술과의 관계 |
|---|---|---|
| `control/config` write | **있다** | 이 문서 토픽 표가 옛 이름 `config/runtime` + `❌ 대기` 로 남아 있어 실측과 반대였다 → 이 MR 에서 행을 고쳤다 |
| `device/cooler` · `device/air` · `device/water-pump` read | **셋 다 있다** | 장치 **상태** 축이다. 이 문서 표의 `commands/device/*`(BE→Pico 수동 제어)와 **다른 토픽**이다. 상태 축 계약은 [`../S15P11E205-231-actuator-status-design.md`](../S15P11E205-231-actuator-status-design.md) |
| `state` · `status/connection` · `ack` · `commands/device/*` · `commands/emergency-stop` | **backend_e205 항목에 없었다** | 표의 `❌ 대기` 와 일치한다 |

그래서 `MQTT_CONTROL_CONFIG_ENABLED=true` 는 **EC2 에서 안전하다** — 브로커가 발행을 받아들인다(write 권한 있음 · 거부 0건).
2026-08-05 에 EC2 `.env` 를 `true` 로 바꾸고 재기동한 뒤 `PUT /api/v1/tanks/1/devices` 로 발행까지 확인했다.
스위치 자체 설명은 `.env.example` 의 `MQTT_CONTROL_CONFIG_ENABLED` 주석에 있다.

🔴 **이 측정으로 확인된 것은 브로커 단계까지다.** "발행이 성공했다" 를 "기기가 반영했다" 로 읽지 마라 —
이 토픽에서 그 혼동이 정확히 이 플래그를 만든 이유다.

펌웨어 쪽 관문(`TankSettingPublisher` javadoc ②)은 **저장소 코드 기준으로는 해소되어 있다** —
`smartFishTank_HW/topics.py:13,19`(구독 목록에 `CONTROL_CONFIG` QoS 1) · `main.py:303`(구독) ·
`main.py:796`(분기) · `main.py:744`(`_handle_control_config`). 단 **실기기에 그 빌드가 올라갔는지는
이번에 확인하지 않았다** — 저장소 코드와 플래시된 펌웨어는 다를 수 있다.

### 저장소 사본 `infra/mosquitto/acl` 과의 관계

그 파일은 **브로커가 읽는 파일이 아니다** — 로컬 재현용이고 문서 역할만 한다.
`S15P11E205-257`(`6c8fd1d`)이 `control/config` 의 read·write 두 줄을 더해 **실측과 맞췄다.**

남은 불일치 둘은 그 파일 소유 티켓에서 정리한다 (이 문서에 기록만 해 둔다):

| 사본의 서술 | 2026-08-05 실측 |
|---|---|
| `# EC2 aclfile 의 backend_e205 에는 device/* 항목이 **아예 없다.**` | **틀렸다.** `device/cooler` · `device/air` · `device/water-pump` read 가 셋 다 있다 |
| `🔴 [EC2 요청 필요] control/config 발행` | **이미 적용돼 있다.** `backend_e205` 의 write 가 있고 거부 0건이다 |

옛 이름 `config/runtime` 행도 read·write 양쪽에 남아 있다. 실브로커에는 그 이름이 없었다.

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
| `smartfishtank/e205/status/feeder` | 1 | ✓ | O | ✅ 있음 | 급여기 상태 |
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
| `smartfishtank/e205/control/config` | 1 | ✓ | ✅ 있음 | 자동제어 4축 + 자동급여 ON/OFF. **옛 이름 `config/runtime`** (`S15P11E205-246` 에서 개명, 펌웨어 `topics.py:13` 이 정본). ACL 은 [2026-08-05 실측](#ec2-실브로커-acl-실측-2026-08-05) 확인 |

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

**HW 주도.** 백엔드가 `control/config`(옛 이름 `config/runtime`)로 **어종별 임계값**을 내려보내면 HW 가 제어한다.
백엔드는 **모니터링·알림** 담당.

## 급여량 단위

**서보 모터 회전 시간(초)으로 발행한다.**

```
사용자 입력 5g → feeding_schedule.amount_g (DB 는 그램)
              ÷ actuator.feed_g_per_sec (백엔드가 실측·소유)
              → durationSec → MQTT 발행
```
- **g↔초 변환은 백엔드 담당.** Pico 는 받은 초만큼 돌린다.
- 양쪽이 모두 보정하면 사료가 몇 배로 나온다. `config/calibration` 을 쓰지 않는 이유이기도 하다.
- 계수를 바꾸면 **`config/feeder/schedules` 를 재발행해야 한다** — retained 목록은 옛 계수로 계산된 초 그대로 남아 있다.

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
- **명령은 `retain=false`** — retain 을 걸면 재접속한 기기가 옛 `FEED_NOW` 를 다시 받아 **유령 급여**가 난다.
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

## ⚠️ 미확정 (HW 회신 대기, 2026-07-29)

- **payload 실물** — `commands/result` · `ack` · `state`, telemetry 의 `power[]` · `errors[]` · `connectivity{}`. **HW 가 정리 중.**
- **`control/config` payload 스키마** — 백엔드가 어종별 임계값을 어떤 구조로 내려보낼지. 자동제어 4축 부분은 `ControlConfigMessage` 로 구현됐다(`S15P11E205-256` 이 형식 소유).
- **`commands/result` 의 `status` 값 전체 집합** — DB ENUM 을 이걸로 정의하므로 추측 금지.
- **예약 급여 결과 경로** — Pico 자체 실행분의 결과가 어느 토픽으로 오는지, `commandId` 자리에 무엇이 들어오는지.
- **명령 중복 수신 방어 주체** — QoS1 재전송 시 Pico 가 `commandId` 로 거르는지. 안 거르면 사료가 두 번 나간다.
- **retained 예약 재수신 시 지나간 예약 재실행 여부.**
- **`ai` vs `vision`**: ACL 은 `smartfishtank/e205/ai`. Jetson 실제 발행 토픽 확인 필요. `ai`/`heartbeat` 의 QoS·retain 도 미명시.
- **식별자 `e205`**: 팀 코드인지 어항 식별자인지. payload 의 `aquariumId` 도 `"e205"` 라 개념이 겹친다. 멀티 어항 확장 시 재합의.

## 로컬 ACL 재현
`infra/mosquitto/setup-local-broker.sh` 실행 → `acl` + 로컬 더미 비번으로 `mqtt-local` 기동.
계정 4종(`backend_e205`/`raspi_e205`/`jetson_e205`/`frontend_e205_ro`) 생성. 자세한 건 `infra/mosquitto/README.md`.
