# infra/mosquitto — 로컬 MQTT 브로커 (EC2 ACL 재현 + v2.0 선반영)

> MQTT 브로커 **정본은 EC2 `smart-fish-mosquitto`**(HW 운영, 우리 `docker-compose` 밖). 이 폴더는 **로컬 개발에서 EC2와 같은 ACL을 재현**하기 위한 도구다. 토픽 계약 전문은 [`../../docs/api-spec/mqtt-topic-contract.md`](../../docs/api-spec/mqtt-topic-contract.md).

## ⚠️ 지금 이 폴더의 `acl` 은 EC2 의 순수 사본이 아니다

| | 상태 | 기준일 |
|---|---|---|
| EC2 `aclfile` (정본) | 계약 **v1** — 토픽 4종 + Jetson 2종 | 2026-07-24 |
| 이 폴더의 `acl` | 계약 **v2.0 선반영** | 2026-07-29 |

`acl` 안에서 **`[v2.0 선반영]`** 표시가 붙은 줄은 **EC2 에 아직 없다.** 그 토픽들은 로컬 `mqtt-local` 에서만 통하고, EC2 에서는 조용히 버려진다. HW 에 갱신을 요청해 둔 상태다.

**EC2 aclfile 은 HW 팀 소유다 — 직접 수정하지 않는다.** 우리 레포의 이 파일만 고친다.

## 왜 필요한가
- 그냥 `eclipse-mosquitto`(익명 전체허용)로 개발하면, **로컬에선 아무 토픽이나 통과**한다.
- 근데 EC2는 `allow_anonymous false` + ACL이라 **ACL에 없는 토픽/방향은 조용히 거부**된다. → "로컬 OK, EC2 조용사망" 함정.
- 이 폴더의 `acl`로 브로커를 띄우면 **그 함정을 로컬에서 미리 잡는다.**
- v2.0 선반영 덕분에 **EC2 ACL 갱신을 기다리지 않고** 새 토픽으로 개발·검증할 수 있다.

## ❗ ACL 위반은 코드로 감지할 수 없다 — 실측 (2026-07-29, mosquitto 2.1.2)

| | 동작 |
|---|---|
| **발행** | 브로커가 조용히 버린다. PUBACK 은 정상적으로 온다 |
| **구독** | **SUBACK 0 (허가)로 응답하고, 메시지 전달 시점에 조용히 거른다** |

```
foo/bar/baz 구독 시도 → Subscribed (mid: 1): 0      ← 계약에 없는 토픽인데 허가
frontend_e205_ro → commands/result 구독 → SUBACK 0  ← 허가
                                        → 수신 0건   ← 전달 시점에 차단
```

> **옛 서술("sub SUBACK 0x80 이라 `subscribe()` 반환값으로 잡는다")은 틀렸다.** 실측과 다르다.
> 증상은 **"구독 성공 로그는 찍히는데 메시지가 안 옴"** 하나뿐이라, 애플리케이션이 알아챌 방법이 없다.

**그래서 방어 수단은 둘뿐이다.**
1. `MqttTopicsTest` — 토픽 문자열을 **완전 리터럴**로 고정
2. **이 폴더의 로컬 브로커로 왕복 테스트** — 발행 후 실제로 도착하는지 확인. ACL 누락을 사전 검출하는 **유일한** 방법

## 파일
| 파일 | 뭐 |
|---|---|
| `acl` | 토픽 권한 목록 (비밀번호 없음). EC2 사본 + **v2.0 선반영**. 위 표 참조 |
| `setup-local-broker.sh` | 위 `acl` + 로컬 더미 비번으로 `mqtt-local` 컨테이너 기동 |

## 사용
```bash
cd infra/mosquitto
./setup-local-broker.sh            # 더미 비번 'localdev'로 mqtt-local 기동
# 또는 ./setup-local-broker.sh mypw
```
- 생성 계정 4종: `backend_e205` / `raspi_e205` / `jetson_e205` / `frontend_e205_ro`(읽기 전용)
- IntelliJ Run Configuration > Environment variables:
  `MQTT_USERNAME=backend_e205;MQTT_PASSWORD=localdev;MQTT_CLIENT_ID=be-e205-dev-본인이름`
  (**Spring 은 `.env` 를 읽지 않는다** — `.env` 는 `docker compose` 전용)
- `MQTT_CLIENT_ID` 는 사람마다 달라야 한다. 겹치면 **서로 연결을 끊는다.**
- 익명 테스트용 `mqtt-sandbox`(전체허용)와 둘 다 1883이라 **동시 사용 불가** — 하나만 띄운다.

## 검증 (왕복 테스트)

발행이 실제로 도착하는지 확인하는 게 핵심이다. **구독 성공 여부는 믿을 수 없다.**

```bash
# 급여기 흉내 — 구독
docker exec mqtt-local mosquitto_sub -u raspi_e205 -P localdev \
  -t 'smartfishtank/e205/commands/feeder' -v

# 백엔드 흉내 — 발행 (위 창에 뜨면 통과, 안 뜨면 ACL 위반)
docker exec mqtt-local mosquitto_pub -u backend_e205 -P localdev -q 1 \
  -t 'smartfishtank/e205/commands/feeder' -m '{"probe":1}'

# 읽기 전용 계정 검증 — 이건 도착하지 "않아야" 정상
docker exec mqtt-local mosquitto_pub -u frontend_e205_ro -P localdev -q 1 \
  -t 'smartfishtank/e205/telemetry' -m '{"probe":1}'
```

> 권한은 **"되는 것"보다 "안 되는 것"** 을 확인해야 증명된다.

## ⚠️ 규칙
- **실제 비밀번호(EC2 passwd)는 절대 커밋 금지.** 로컬 비번은 더미로 스크립트가 생성.
- `acl`(토픽 목록)은 비밀 아님 → 형상관리 OK. `passwd`(비번)는 비밀 → 커밋 금지.
- `setup-local-broker.sh` 는 **개발자 로컬 PC 전용**이다. EC2 에서 실행하면 팀 브로커 자리를 뺏는다(스크립트에 방어 로직 있음).
- EC2 ACL이 갱신되면 이 `acl` 의 `[v2.0 선반영]` 표시를 걷어내고 기준일을 맞춘다.

## HW 협의 대기 (미확정)
- **ACL 갱신** — v2.0 신규 토픽 + `frontend_e205_ro` 계정 생성 (최우선)
- **WSS 리스너** — 프론트가 브라우저에서 직접 구독하려면 필요. 1883 TCP 만으로는 접속 불가
- payload 실물, `ai` vs `vision` 토픽명 등 — [`mqtt-topic-contract.md`](../../docs/api-spec/mqtt-topic-contract.md) §미확정 참조
