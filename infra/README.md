# infra — 인프라 설정 모음

> 실행 방법은 [루트 `README.md`](../README.md) 를 보세요.
> 이 문서는 **각 설정이 왜 그렇게 되어 있는지**를 다룹니다.

---

## 구성

```
infra/
├── mysql/
│   └── my.cnf                     MySQL 서버 설정
├── mosquitto/
│   ├── acl                        로컬 브로커 ACL (EC2 정본의 사본)
│   ├── setup-local-broker.sh      로컬 브로커 기동 스크립트
│   └── README.md                  ▸ 토픽 계약과 ACL 상세
└── nginx/
    ├── smartfishtank-api.conf     리버스 프록시 설정
    └── README.md                  ▸ EC2 적용 런북
```

각 하위 폴더에 **자체 README** 가 있습니다. 이 문서는 전체 그림과 공통 원칙만 다룹니다.

---

## 전체 배치

```
                    인터넷
                       │  :80
                  ┌────▼─────┐
                  │  Nginx   │   /api · /actuator 만 프록시
                  └────┬─────┘
                       │  127.0.0.1:8081
   ┌───────────────────▼───────────────────┐
   │             EC2 (단일 인스턴스)          │
   │                                       │
   │  ┌─────────┐  ┌───────┐  ┌─────────┐  │
   │  │ sft-app │──│ MySQL │  │  Redis  │  │   docker-compose 관리
   │  └────┬────┘  └───────┘  └─────────┘  │
   │       │                               │
   │       │  MQTT :1883                   │
   │  ┌────▼──────────────────┐            │
   │  │ smart-fish-mosquitto  │            │   ⚠️ compose 밖. 하드웨어 팀 운영
   │  └───────────────────────┘            │
   └───────────────────────────────────────┘
```

### ⚠️ 브로커는 우리 `docker-compose` 밖에 있습니다

`smart-fish-mosquitto` 는 **하드웨어 팀이 운영**하는 별도 컨테이너입니다.
카메라 스트리밍(`smart-fish-mediamtx`)도 마찬가지입니다.

**우리 compose 로 재시작하거나 설정을 바꾸지 마세요.** 다른 파트의 작업이 끊깁니다.
로컬 개발에서는 `infra/mosquitto/` 로 **같은 ACL 을 재현한 별도 브로커**를 띄웁니다.

---

## 포트 배치

| 포트 | 용도 | 노출 |
|---|---|---|
| `80` | Nginx | 인터넷 공개 |
| `8081` | 애플리케이션 | `127.0.0.1` 만 — Nginx 를 통해서만 접근 |
| `8080` | **Jenkins 가 점유** | 그래서 앱이 8081 을 씁니다 |
| `3306` · `6379` | MySQL · Redis | `127.0.0.1` 만 |
| `1883` · `9001` | MQTT · WebSocket | 기기·프론트가 직접 접속 |

### `127.0.0.1` 바인딩의 의미

```yaml
ports: ["127.0.0.1:${MYSQL_PORT:-3306}:3306"]
```

**앞에 `127.0.0.1:` 을 붙이지 않으면 인터넷에 그대로 열립니다.**
Docker 는 방화벽(ufw) 규칙을 우회해 `iptables` 에 직접 규칙을 넣기 때문에,
방화벽에서 막았다고 생각해도 실제로는 공개되어 있습니다.

애플리케이션끼리는 컨테이너 이름(`mysql`, `redis`)으로 통신하므로 포트 노출이 필요 없습니다.
호스트 포트 매핑은 **개발자가 DB 도구로 붙기 위한 용도**일 뿐입니다.

---

## `mysql/my.cnf`

```ini
character-set-server = utf8mb4          # 이모지 포함 저장
collation-server     = utf8mb4_unicode_ci
default-time-zone    = '+00:00'         # UTC 통일

log_bin                    = mysql-bin  # 시점 복구(PITR) 대비
binlog_expire_logs_seconds = 604800     # 7일 보존

max_connections = 200
```

### 시간대를 UTC 로 고정한 이유

**저장은 UTC, 표시는 각자.** 서버·DB·애플리케이션이 서로 다른 시간대면
"이 값이 어느 시간대인가" 를 매번 따져야 하고, 그러다 결국 틀립니다.

> ⚠️ 다만 JDBC URL 에 `serverTimezone=Asia/Seoul` 이 들어 있어,
> **DB 에 직접 SQL 로 조회하면 값이 9시간 밀려 보입니다.**
> 애플리케이션을 통한 조회는 드라이버가 되돌려 주므로 정상입니다.
> 이 설정은 정리 대상으로 남아 있습니다.

### binlog 를 켠 이유

특정 시점으로 복구(PITR)하려면 binlog 가 필요합니다.
켜져 있지 않으면 **백업 시점 이후의 변경을 되살릴 방법이 없습니다.**
7일 보존은 디스크와 복구 가능 구간의 절충입니다.

---

## `mosquitto/`

로컬 개발에서 **EC2 와 같은 ACL 을 재현**하는 도구입니다.

```bash
bash infra/mosquitto/setup-local-broker.sh
```

### ⚠️ ACL 위반은 오류를 주지 않습니다

```
발행   PUBACK 이 정상적으로 오고, 브로커가 조용히 메시지를 버림
구독   SUBACK 0(허가)으로 응답한 뒤, 전달 시점에 조용히 거름
```

증상이 **"보냈는데 안 옴" 하나뿐**이라 원인 추적이 매우 어렵습니다.

그래서 두 가지를 지킵니다.

```
1. 토픽 문자열은 MqttTopics 상수로만 만든다 — 직접 조립 금지
2. 로컬 브로커 왕복 테스트로 실제 도착 여부를 확인한다
```

**왕복 테스트가 ACL 누락을 사전에 잡아내는 유일한 방법**입니다.

토픽별 QoS·retain·방향은 [`docs/api-spec/mqtt-topic-contract.md`](../docs/api-spec/mqtt-topic-contract.md) 가 정본이고,
그 정본의 근거는 **EC2 브로커의 실제 ACL 파일**입니다.

---

## `nginx/`

외부 요청을 `/api` · `/actuator` 로만 프록시합니다.

```nginx
upstream smartfishtank_backend {
    server 127.0.0.1:8081;
    keepalive 32;
}
```

### `/stream` 경로 설정은 현재 사용하지 않습니다

```nginx
location ~ ^/api/v1/tanks/[^/]+/stream$ {
    proxy_buffering off;
    proxy_cache off;
}
```

SSE(Server-Sent Events)를 대비해 넣어둔 설정입니다.
**SSE 는 2026-07-31 에 폐기했고 이 경로를 처리하는 코드가 없습니다.**

실시간은 이렇게 대체했습니다.

```
센서 실시간   앱이 MQTT telemetry 를 직접 구독
알림          FCM 푸시
명령 결과     폴링 GET /tanks/{id}/commands/{id}
```

설정 자체는 무해하므로 남겨두었습니다. 나중에 스트리밍이 필요해지면 그대로 쓸 수 있습니다.

### HTTPS 는 아직 없습니다

현재 `:80` 만 열려 있습니다. 모바일 앱은 `usesCleartextTraffic` 설정으로 HTTP 를 허용해 접속합니다.

---

## 비밀 정보

```
.env                커밋하지 않습니다. compose 가 읽어 컨테이너에 주입합니다
Firebase 키          커밋하지 않습니다. 서버 파일시스템에 두고 경로만 지정합니다
브로커 계정·비밀번호   .env 로 주입합니다
```

`.env` 는 배포 스크립트의 `rsync --exclude='.env'` 로도 보호됩니다.
**저장소에서 받은 파일이 서버의 `.env` 를 덮어쓰지 않습니다.**

---

## 배포

```bash
# Jenkins 가 develop 머지 시 자동 실행
sudo /usr/local/bin/sft-deploy.sh
```

스크립트가 하는 일:

```
1. 빌드 산출물을 /home/ubuntu/sft-deploy 로 복사   (.env 는 제외)
2. 그곳에서 docker compose up -d --build --wait app
```

### 별도 디렉터리로 복사하는 이유

Jenkins 작업공간(`/var/lib/jenkins`)을 **snap 으로 설치된 Docker 가 읽지 못합니다.**
snap 패키지가 파일시스템 접근을 제한하기 때문입니다.

### `--wait` 이 필요한 이유

`docker compose up -d` 는 **컨테이너가 뜨기만 하면 성공을 반환**합니다.
마이그레이션 실패나 스키마 검증 실패로 재시작이 반복돼도 CI 는 성공으로 표시됩니다.

```
compose 의 healthcheck  +  배포의 --wait     둘이 짝이어야 의미가 있습니다
```

`--wait` 이 healthcheck 결과를 기다려 비정상이면 비0 으로 종료하고,
그때 비로소 Jenkins 가 실패로 표시합니다.
