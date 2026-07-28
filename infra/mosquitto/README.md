# infra/mosquitto — 로컬 MQTT 브로커 (EC2 ACL 재현)

> MQTT 브로커 **정본은 EC2 `smart-fish-mosquitto`**(HW 운영, 우리 `docker-compose` 밖). 이 폴더는 **로컬 개발에서 EC2와 같은 ACL을 재현**하기 위한 사본·도구다. 토픽 계약 전문은 [`../../docs/api-spec/mqtt-topic-contract.md`](../../docs/api-spec/mqtt-topic-contract.md).

## 왜 필요한가
- 그냥 `eclipse-mosquitto`(익명 전체허용)로 개발하면, **로컬에선 아무 토픽이나 통과**한다.
- 근데 EC2는 `allow_anonymous false` + ACL이라, **ACL에 없는 토픽/방향은 조용히 거부**(pub 버려짐, sub SUBACK 0x80). → "로컬 OK, EC2 조용사망" 함정.
- 이 폴더의 `acl`로 브로커를 띄우면 **그 함정을 로컬에서 미리 잡는다.**

## 파일
| 파일 | 뭐 |
|---|---|
| `acl` | EC2 aclfile **사본**(토픽 권한만, 비밀번호 없음). 기준일 2026-07-27 |
| `setup-local-broker.sh` | 위 `acl` + 로컬 더미 비번으로 `mqtt-local` 컨테이너 기동 |

## 사용
```bash
cd infra/mosquitto
./setup-local-broker.sh            # 더미 비번 'localdev'로 mqtt-local 기동
# 또는 ./setup-local-broker.sh mypw
```
- 앱 로컬 `.env`: `MQTT_USERNAME=backend_e205`, `MQTT_PASSWORD=localdev`
- 익명 테스트용 기존 `mqtt-sandbox`(전체허용)는 그대로 두고, ACL 검증은 `mqtt-local`(1883)로. 둘 다 1883이라 **동시 사용 불가** — 하나만 띄운다.

## ⚠️ 규칙
- **실제 비밀번호(EC2 passwd)는 절대 커밋 금지.** 로컬 비번은 더미로 스크립트가 생성.
- `acl`(토픽 목록)은 비밀 아님 → 형상관리 OK. `passwd`(비번)는 비밀 → 커밋 금지.
- EC2 ACL이 바뀌면 이 `acl` 사본도 갱신(기준일 표기).

## HW 협의 대기 (미확정)
- `ai` vs `vision` 토픽명, `telemetry`/`event` 추가 여부, `mosquitto.conf`+`aclfile`을 이 폴더로 형상관리할지 — [`mqtt-topic-contract.md`](../../docs/api-spec/mqtt-topic-contract.md) §미확정 참조.
