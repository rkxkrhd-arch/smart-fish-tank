# MQTT 토픽 계약 (SmartFishTank)

> **정본(source of truth) = EC2 `smart-fish-mosquitto` 브로커의 `aclfile`.**
> 이 문서는 그 **사본**이며 기준일 **2026-07-27**. 코드·다른 문서가 브로커 ACL과 다르면 **브로커 ACL이 이긴다.**
>
> ⚠️ **MQTT 토픽은 "생성"하는 게 아니라 그냥 메시지에 붙는 문자열 주소다.** ACL에 없는 토픽으로 pub/sub 하면 **에러 없이 조용히 버려진다.** 그래서 이 목록을 글자 그대로 따라야 한다.

## 브로커
- **실서버:** `i15e205.p.ssafy.io:1883` (= `43.202.42.169`, HW 운영), `allow_anonymous false` + ACL 강제.
- **로컬:** `infra/mosquitto/` 로 동일 ACL 재현 (아래 §로컬).

## 계정
| 계정 | 주체 |
|---|---|
| `backend_e205` | Spring Boot 백엔드 |
| `raspi_e205` | Raspberry Pi (급여기) |
| `jetson_e205` | Jetson (AI) |

## 토픽 — 전부 `smartfishtank/e205/…` 접두어 (**full namespace 필수**)
| 토픽 | 발행(write) | 구독(read) | QoS | retain | 용도 |
|---|---|---|---|:---:|:---:|---|
| `smartfishtank/e205/commands/feeder` | backend_e205 | raspi_e205 | 1 | **false** | 수동 급여 명령 (BE→Pi) |
| `smartfishtank/e205/config/feeder/schedules` | backend_e205 | raspi_e205 | 1 | **true** | 예약 전체목록 (BE→Pi) |
| `smartfishtank/e205/commands/result` | raspi_e205 | backend_e205 | 1 | false | 급여 실행 결과 (Pi→BE) |
| `smartfishtank/e205/status/feeder` | raspi_e205 | backend_e205 | 1 | **true** | 급여기/기기 상태 (Pi→BE) |
| `smartfishtank/e205/ai` | jetson_e205 | backend_e205 | ? | ? | AI 분석 결과 (Jetson→BE) |
| `smartfishtank/e205/heartbeat` | jetson_e205 | backend_e205 | ? | ? | Jetson 하트비트 (Jetson→BE) |

## ⚠️ 미확정 — HW 확인 필요 (2026-07-27)
- **`ai` vs `vision`**: ACL은 `smartfishtank/e205/ai`인데, `api-spec` 문서 일부는 `smartfishtank/{tankId}/vision`으로 적혀 있음. **Jetson이 실제 발행하는 토픽 확인 필요.** (BE는 확인된 쪽을 구독)
- **`telemetry`/`event` 부재**: 일반 센서 배치·이상이벤트 토픽이 **ACL에 없음.** HW가 일반 센서를 MQTT로 발행하는지 미정. `system-architecture.md`의 `{tankId}/telemetry`는 **설계 목표이며 미구현.**
- **식별자 `e205` vs `{tankId}`**: 현재 단일 어항이라 **`e205` 리터럴 고정.** 멀티 어항 확장 시 표기 규칙 재합의.
- `ai`/`heartbeat`의 QoS·retain 미명시.

## 코드 주의 (BE)
1. **항상 절대(full) 문자열.** `commands/result`(축약) ≠ `smartfishtank/e205/commands/result`(완전체) — 이 둘은 남남이다. 코드에선 BASE(`smartfishtank/e205`)와 조립해서 완전체로 pub/sub.
2. ACL에 없는 토픽/방향 → **pub은 조용히 버려짐, sub은 SUBACK 0x80**(Paho는 예외를 안 던지니 `subscribe()` 반환값 확인). **로컬 익명 브로커에선 안 잡히고 EC2에서만 터진다** → §로컬로 사전 검출.

## 로컬 ACL 재현 {#로컬}
`infra/mosquitto/setup-local-broker.sh` 실행 → EC2와 **동일 ACL + 로컬 더미 비번**으로 `mqtt-local` 브로커 기동. 자세한 건 `infra/mosquitto/README.md`.
