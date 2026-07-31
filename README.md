# SmartFishTank

해수어항 IoT 모니터링 — 백엔드 / 인프라.

## 사전 요구

| | 확인 | 비고 |
|---|---|---|
| **JDK 21** | `javac -version` | **JRE 로는 안 된다.** Gradle 툴체인이 `languageVersion=21` 이라 javac 가 필요하다 |
| Docker · Docker Compose | `docker compose version` | 인프라(mysql/redis) 기동용 |

> `java -version` 만 보면 안 된다. JRE 만 깔려 있으면 빌드가 `Failed to calculate javaCompiler` 로 죽는다.

## 실행 방법 두 가지

어느 쪽이든 **먼저 환경변수 파일부터** 만든다.

```bash
cp .env.example .env          # 최초 1회 — 값 채우기
```

빠뜨렸을 때 증상이 두 갈래로 갈린다.

- **`.env` 파일이 아예 없으면** compose 가 `env file ... .env not found` 로 **즉시 실패**한다(exit 1). app 의 `env_file: .env` 때문이라 `docker compose up -d mysql redis` 처럼 서비스를 골라 띄워도 똑같이 막힌다.
- **파일은 있는데 값이 비어 있으면** compose 는 `The "MYSQL_ROOT_PASSWORD" variable is not set` 경고만 내고 **그대로 진행**한다. 그러다 mysql 이 `Database is uninitialized and password option is not specified` 로 죽는다 — 원인은 비번 누락인데 에러는 mysql 이 뱉으니 헷갈린다.

### A. 전부 Docker — 그냥 돌려보고 싶을 때

```bash
docker compose up -d          # mysql·redis 기동 후 app 부팅, Flyway 가 V1 스키마 자동 적용
docker compose logs -f app
```

### B. 인프라만 Docker + 앱은 IDE/Gradle — 백엔드 개발할 때

```bash
docker compose up -d mysql redis     # 앱 제외하고 인프라만
```

그다음 앱은 IDE 나 Gradle 로 띄운다. **단, 환경변수를 직접 넣어야 한다 — 아래 섹션이 핵심이다.**

```bash
cd backend && ./gradlew bootRun
```

| 서비스 | 주소 | 비고 |
|---|---|---|
| MySQL | `127.0.0.1:3306` | 외부 비공개(127.0.0.1 바인딩) |
| Redis | `127.0.0.1:6379` | 〃 |
| App (compose) | `127.0.0.1:8081` → 컨테이너 8080 | 8080 은 EC2 Jenkins 점유. nginx 가 `/api` 프록시 |
| App (IDE/gradlew) | `localhost:8080` | 컨테이너를 안 거치니 그대로 8080 |
| Swagger UI | `/swagger-ui.html` | |
| Health | `/actuator/health` | |

MQTT 브로커는 우리 compose 밖이다 — EC2 는 HW팀이 호스트 1883(`smart-fish-mosquitto`)에 운영한다.

## ⚠️ Spring 은 `.env` 를 읽지 않는다

**이 프로젝트에서 가장 많이 밟는 함정이다.**

`backend/build.gradle` 에 dotenv 계열 의존성이 **없다.** `.env` 를 읽는 것은 `docker-compose.yml` 의 `env_file: .env` 하나뿐이다.

→ **`.env` 는 `docker compose` 전용 파일이다.**
→ IntelliJ 나 `./gradlew bootRun` 으로 띄우면 `.env` 를 **완전히 무시한다.**

이걸 모르면 "분명히 `.env` 고쳤는데 왜 안 먹지"로 반나절이 날아간다.

### 그리고 값도 그대로 쓰면 안 된다

`.env` 의 호스트 이름은 **컨테이너 안에서만** 유효하다. IDE 는 호스트에서 도니까 전부 `localhost` 로 바꿔야 한다.

| 키 | `.env` (컨테이너용) | IDE/gradlew 용 |
|---|---|---|
| `DB_HOST` | `mysql` | **`localhost`** |
| `REDIS_HOST` | `redis` | **`localhost`** |
| `MQTT_HOST` | `host.docker.internal` | **`localhost`** |

### IntelliJ

`Run/Debug Configurations` > 해당 Application > **`Environment variables`** 에 아래를 통째로 붙여넣는다(구분자 `;`).

```
DB_HOST=localhost;DB_PORT=3306;DB_NAME=smartfishtank;DB_USERNAME=sft;DB_PASSWORD=<본인값>;REDIS_HOST=localhost;REDIS_PORT=6379;REDIS_PASSWORD=<본인값>;MQTT_ENABLED=false
```

### `./gradlew bootRun`

```bash
cd backend
DB_HOST=localhost DB_USERNAME=sft DB_PASSWORD='<본인값>' \
REDIS_HOST=localhost REDIS_PASSWORD='<본인값>' \
MQTT_ENABLED=false \
./gradlew bootRun
```

`.env` 를 이미 채워놨다면 셸에서 이렇게 재사용할 수도 있다(값을 화면에 찍지 않는다).

```bash
cd backend
(set -a; source ../.env; set +a; DB_HOST=localhost REDIS_HOST=localhost MQTT_HOST=localhost ./gradlew bootRun)
```

프로파일은 지정하지 않으면 `dev` 다(`SPRING_PROFILES_ACTIVE` 기본값).

## MQTT 로컬 브로커 (선택 — MQTT 작업할 때만)

MQTT 를 안 건드리면 **`MQTT_ENABLED=false` 로 끄고 그냥 개발하면 된다.** 앱은 브로커 없이도 뜬다(연결 실패를 로그만 남기고 죽지 않는다). 다만 켜둔 채 브로커가 없으면 부팅 때 `[MQTT] connect failed` 가 남고, 이후 발행은 전부 `publish rejected (not connected)` 로 실패한다.

붙여야 한다면 EC2 와 **같은 ACL 을 재현한 로컬 브로커**를 쓴다.

```bash
cd infra/mosquitto && ./setup-local-broker.sh     # 컨테이너 mqtt-local, 더미 비번 'localdev'
```

```
MQTT_HOST=localhost;MQTT_PORT=1883;MQTT_USERNAME=backend_e205;MQTT_PASSWORD=localdev;MQTT_CLIENT_ID=be-e205-본인이름
```

- **EC2 실비밀번호는 절대 로컬에 쓰지 않는다.** 스크립트가 더미 비번을 만든다.
- **`MQTT_CLIENT_ID` 는 사람마다 달라야 한다.** MQTT 는 같은 clientId 로 중복 접속하면 이전 연결을 강제로 끊는다 — 둘이 같으면 서로 튕겨낸다.
- 브로커는 1883 하나만 쓸 수 있다. 기존 `mqtt-sandbox` 등이 떠 있으면 먼저 정리한다.
- ⚠️ **EC2 실브로커에 `commands/feeder` 를 발행하지 말 것.** 라즈베리파이가 켜져 있으면 실제로 사료가 나온다. 발행 테스트는 `mqtt-local` 에서만.

토픽 계약: [`docs/api-spec/mqtt-topic-contract.md`](docs/api-spec/mqtt-topic-contract.md) · 브로커 설정: [`infra/mosquitto/README.md`](infra/mosquitto/README.md)

## 트러블슈팅

| 증상 | 원인 | 조치 |
|---|---|---|
| `.env` 고쳤는데 반영 안 됨 | IDE/gradlew 는 `.env` 를 안 읽음 | Run Config 의 Environment variables 사용 |
| 〃 (compose 인데도) | 컨테이너가 재생성되지 않음 | `docker compose up -d app` (`restart` 아님) |
| `Failed to calculate javaCompiler` | JRE 만 설치됨 | JDK 21 설치 후 `javac -version` 확인 |
| `env file .env not found` (compose 즉시 실패) | `.env` 파일 없음 | `cp .env.example .env` |
| mysql 이 `Database is uninitialized` | `.env` 는 있으나 비번이 비어 있음 | `.env` 값 채우기 |
| `Communications link failure` | IDE 인데 `DB_HOST=mysql` | `DB_HOST=localhost` 로 |
| MQTT `Not authorized to connect` | 계정·비번 누락 | `MQTT_USERNAME` · `MQTT_PASSWORD` 확인 |
| MQTT 연결이 자꾸 끊김 | `MQTT_CLIENT_ID` 가 남과 겹침 | 본인 이름을 붙여 유일하게 |
| 부팅 로그에 `[MQTT] connect failed` | 브로커 없음 (앱은 정상 기동) | 안 쓰면 `MQTT_ENABLED=false` |
| 브로커가 안 뜸 | 1883 포트 충돌 | `docker ps` 로 기존 브로커 확인 후 정리 |
| 포트 3306/6379 충돌 | 호스트에 이미 MySQL/Redis | 기존 것을 끄거나 `.env` 의 `MYSQL_PORT`/`REDIS_PORT` 변경 |

## 스키마 (Flyway)

- 정본: `backend/src/main/resources/db/migration/V1__init.sql`
- 앱 부팅 시 **Spring Flyway 가 자동 migrate** (`ddl-auto=validate`). 별도 마이그레이터 없음.
- **엔티티로 테이블을 만들지 않는다.** 스키마 변경은 마이그레이션 파일 추가로만.

## 배포 (Approach A — 단일 EC2)

Jenkins 가 같은 호스트에서 로컬 compose 로 배포한다. 트리거는 Job UI 의 Poll SCM.

```bash
sudo docker compose up -d --build app    # 앱만 재빌드, 인프라(mysql/redis)는 named volume 으로 보존
```
