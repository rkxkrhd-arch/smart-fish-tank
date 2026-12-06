# Smart Fish Tank

해수어항의 수질과 물고기 상태를 센서와 카메라로 지켜보고, 이상이 생기면 어항이 스스로 대응하면서 앱으로 알려 주는 IoT·AI 스마트 어항이다.

| 항목 | 내용 |
|---|---|
| 개발 기간 | 2026.07.06 ~ 2026.08.14 (약 6주) |
| 플랫폼 | 어항 기기 (Raspberry Pi Pico 2 W · Jetson) · 모바일 앱 |
| 개발 인원 | 6명 |
| 기관 | 삼성 청년 SW · AI 아카데미 15기 공통 프로젝트 (팀 E205) |

- **측정** — 수온·pH·암모니아·수위를 5초마다 재고, 카메라 영상에서 물고기 활동량과 이상행동을 분석한다.
- **자동 제어** — 냉각팬·에어펌프·담수 보충펌프·급여기를 어항 쪽 보드가 직접 제어한다. 서버나 네트워크가 끊겨도 어항은 계속 관리된다.
- **앱** — 실시간 수질과 라이브 영상, 추이 그래프, 이상 알림, 급여·제어 설정, 합사 판정을 한곳에서 본다.

## 실행 화면

<table>
<tr>
<td align="center" valign="top"><img src="docs/screenshots/02-home.png" width="200"/><br/>홈 — 라이브 영상 · 실시간 수질</td>
<td align="center" valign="top"><img src="docs/screenshots/16-home-temperature-caution.png" width="200"/><br/>홈 — 수온 주의 감지</td>
<td align="center" valign="top"><img src="docs/screenshots/17-notifications-live.png" width="200"/><br/>알림 목록</td>
<td align="center" valign="top"><img src="docs/screenshots/10-manual-control.png" width="200"/><br/>자동 제어 · 급여 설정</td>
</tr>
<tr>
<td align="center" valign="top"><img src="docs/screenshots/03-graph-temperature.png" width="200"/><br/>그래프 — 수온</td>
<td align="center" valign="top"><img src="docs/screenshots/05-graph-ph.png" width="200"/><br/>그래프 — pH</td>
<td align="center" valign="top"><img src="docs/screenshots/06b-graph-ammonia-daily.png" width="200"/><br/>그래프 — 암모니아(일별)</td>
<td align="center" valign="top"><img src="docs/screenshots/07-graph-activity.png" width="200"/><br/>그래프 — 활동량</td>
</tr>
<tr>
<td align="center" valign="top"><img src="docs/screenshots/01-onboarding.png" width="200"/><br/>최초 설정 — 어종 · 마리 수</td>
<td align="center" valign="top"><img src="docs/screenshots/11-tank-info.png" width="200"/><br/>내 어항 정보</td>
<td align="center" valign="top"><img src="docs/screenshots/13-cohabit-select.png" width="200"/><br/>합사 후보 선택</td>
<td align="center" valign="top"><img src="docs/screenshots/14-cohabit-result.png" width="200"/><br/>합사 판정 결과</td>
</tr>
</table>

> 위 화면은 로컬에서 백엔드를 띄우고 목데이터(14일치 센서 이력과 가상 기기)를 넣어 캡처한 것이다. 앱은 Expo 웹 빌드를 폰 크기로 띄웠고, 홈의 카메라 영상 자리에는 실제 어항을 찍은 녹화 영상의 한 장면을 넣었다. LLM 키 없이 실행해서 AI 요약·해설 자리에는 대체 문구가 나온다.
> 화면별 설명은 [`mobile/README.md`](mobile/README.md) 에 있다.

## 주요 기능

| 기능 | 내용 |
|---|---|
| 실시간 모니터링 | 홈에서 라이브 영상과 수온·pH·암모니아·염도를 정상/주의/위험 단계와 함께 본다. 센서값은 앱이 MQTT `telemetry` 를 직접 구독해 받는다 |
| 자동 제어 | 수온 → 냉각팬, pH·암모니아 → 에어펌프, 수위 → 담수 보충펌프. 축마다 앱에서 자동 제어를 켜고 끌 수 있다 |
| 급여 | 급여량과 예약 시간을 저장하면 급여기가 정해진 시간에 급여하고, 앱에서 수동 급여도 할 수 있다 |
| 추이 그래프 | 수온·pH·암모니아·활동량을 시간·일 단위로 보고, 최근 24시간 최고·평균·최저와 AI 요약을 함께 본다 |
| 이상 알림 | 단계가 바뀔 때마다 알림을 만들고 FCM 푸시로 보낸다. 종류별 필터, 읽음·삭제, 종류별 수신 설정을 지원한다 |
| 염도 | 사용자가 입력한 기준 염도와 수위 변화(증발)로 현재 염도를 산출한다 |
| AI 행동 분석 | Jetson 이 YOLO26n 과 ByteTrack 으로 물고기를 추적해 활동량과 이상행동 유무를 5초마다 보낸다 |
| 합사 판정 | 넣고 싶은 어종을 고르면 지금 키우는 생물과의 합사 적합도, 생물별 판정, 참고 사항, AI 해설을 보여 준다 |
| 기기 상태 감지 | 기기(Pico·Jetson)의 신호가 일정 시간 끊기면 오프라인으로 판단해 알리고, 복구되면 다시 알린다 |

## 시스템 구성

```mermaid
flowchart LR
    subgraph Tank["어항 (엣지)"]
      PICO["Raspberry Pi Pico 2 W<br/>센서 측정 · 로컬 자동제어 · 급여기"]
      CAM["카메라"]
      JET["Jetson<br/>YOLO26n + ByteTrack"]
    end

    subgraph Server["서버 (AWS EC2)"]
      MQTT[("Mosquitto<br/>MQTT 브로커")]
      MTX["MediaMTX<br/>영상 중계"]
      BE["Spring Boot 백엔드"]
      DB[("MySQL 8")]
      REDIS[("Redis")]
    end

    APP["모바일 앱<br/>Expo · React Native"]
    FCM["Firebase FCM"]
    LLM["SSAFY GMS<br/>LLM"]

    PICO -- "telemetry · 장치 상태" --> MQTT
    JET -- "ai · heartbeat" --> MQTT
    MQTT --> BE
    BE -- "급여 명령 · 제어 설정" --> MQTT
    MQTT -- "명령" --> PICO
    CAM -- "RTSP" --> MTX
    MTX --> JET
    MTX -- "라이브 영상" --> APP
    MQTT -- "telemetry (WebSocket)" --> APP
    APP -- "REST /api/v1" --> BE
    BE --> DB
    BE --> REDIS
    BE -- "알림" --> FCM
    FCM -- "푸시" --> APP
    BE -- "그래프 요약 · 합사 해설" --> LLM
```

생명 유지에 필요한 제어(수온·수위·급여)는 Pico 가 로컬에서 수행한다. 백엔드는 기록·판정·알림을 맡는 감독자라서, 서버가 멈춰도 어항 제어는 계속된다.

## 기술 스택

| 영역 | 기술 |
|---|---|
| Mobile | Expo 54 · React Native 0.81 · React 19 · TypeScript · expo-router · MQTT(WebSocket) · FCM |
| Backend | Java 21 · Spring Boot 3.5 · Spring Data JPA · QueryDSL · Flyway · Eclipse Paho MQTT · Firebase Admin SDK · springdoc-openapi |
| Data | MySQL 8.0 · Redis 7 |
| AI | YOLO26n · ByteTrack · Jetson (JetPack 6, Ultralytics) |
| Firmware | Raspberry Pi Pico 2 W · MicroPython |
| Infra | AWS EC2 · Docker Compose · Nginx · Mosquitto · MediaMTX · Jenkins |
| 외부 서비스 | Firebase Cloud Messaging · SSAFY GMS (LLM) |

## 저장소 구조

```
smart-fish-tank/
├── mobile/              모바일 앱 (Expo · React Native)
├── backend/             백엔드 (Spring Boot)
├── ai/                  Jetson 비전 분석 (YOLO26n · ByteTrack)
├── smartFishTank_HW/    Pico 2 W 펌웨어 (MicroPython)
├── infra/               MySQL · Mosquitto · Nginx 설정
├── docs/                요구사항 · 아키텍처 · API/MQTT 계약 · 설계 문서
├── exec/                빌드·배포 · 외부 서비스 · DB 덤프 · 시연 시나리오
├── docker-compose.yml   mysql · redis · app
└── Jenkinsfile          배포 파이프라인
```

## 문서

| 대상 | 문서 |
|---|---|
| 모바일 앱 | [`mobile/README.md`](mobile/README.md) — 화면 구성, 환경 변수, 푸시 알림 개발 빌드 |
| 백엔드 | [`backend/README.md`](backend/README.md) — 코드 구조와 설계 판단. 실행 방법은 아래 [백엔드 · 인프라 실행](#백엔드--인프라-실행) |
| AI | [`ai/README.md`](ai/README.md) — 처리 흐름, 준비, 실행 |
| 펌웨어 | [`smartFishTank_HW/README.md`](smartFishTank_HW/README.md) — 안전 설정, 업로드 파일, MQTT 계약 |
| 인프라 | [`infra/README.md`](infra/README.md) — MySQL · Mosquitto · Nginx 설정 |
| 빌드·배포·시연 | [`exec/README.md`](exec/README.md) — 빌드·배포 절차, 외부 서비스, DB 덤프, 시연 시나리오 |
| 요구사항 | [`docs/SmartFishTank_요구사항_명세서.md`](docs/SmartFishTank_요구사항_명세서.md) |
| 아키텍처 | [`docs/system-architecture.md`](docs/system-architecture.md) · [`docs/tech-stack-decision.md`](docs/tech-stack-decision.md) |
| MQTT 토픽 계약 | [`docs/api-spec/mqtt-topic-contract.md`](docs/api-spec/mqtt-topic-contract.md) |

---

## 백엔드 · 인프라 실행

### 사전 요구

| | 확인 | 비고 |
|---|---|---|
| **JDK 21** | `javac -version` | **JRE 로는 안 된다.** Gradle 툴체인이 `languageVersion=21` 이라 javac 가 필요하다 |
| Docker · Docker Compose | `docker compose version` | 인프라(mysql/redis) 기동용 |

> `java -version` 만 보면 안 된다. JRE 만 깔려 있으면 빌드가 `Failed to calculate javaCompiler` 로 죽는다.

### 실행 방법 두 가지

어느 쪽이든 **먼저 환경변수 파일부터** 만든다.

```bash
cp .env.example .env          # 최초 1회 — 값 채우기
```

빠뜨렸을 때 증상이 두 갈래로 갈린다.

- **`.env` 파일이 아예 없으면** compose 가 `env file ... .env not found` 로 **즉시 실패**한다(exit 1). app 의 `env_file: .env` 때문이라 `docker compose up -d mysql redis` 처럼 서비스를 골라 띄워도 똑같이 막힌다.
- **파일은 있는데 값이 비어 있으면** compose 는 `The "MYSQL_ROOT_PASSWORD" variable is not set` 경고만 내고 **그대로 진행**한다. 그러다 mysql 이 `Database is uninitialized and password option is not specified` 로 죽는다 — 원인은 비번 누락인데 에러는 mysql 이 뱉으니 헷갈린다.

#### A. 전부 Docker — 그냥 돌려보고 싶을 때

```bash
docker compose up -d          # mysql·redis 기동 후 app 부팅, Flyway 가 V1 스키마 자동 적용
docker compose logs -f app
```

#### B. 인프라만 Docker + 앱은 IDE/Gradle — 백엔드 개발할 때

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

### ⚠️ Spring 은 `.env` 를 읽지 않는다

**이 프로젝트에서 가장 많이 밟는 함정이다.**

`backend/build.gradle` 에 dotenv 계열 의존성이 **없다.** `.env` 를 읽는 것은 `docker-compose.yml` 의 `env_file: .env` 하나뿐이다.

→ **`.env` 는 `docker compose` 전용 파일이다.**
→ IntelliJ 나 `./gradlew bootRun` 으로 띄우면 `.env` 를 **완전히 무시한다.**

이걸 모르면 "분명히 `.env` 고쳤는데 왜 안 먹지"로 반나절이 날아간다.

#### 그리고 값도 그대로 쓰면 안 된다

`.env` 의 호스트 이름은 **컨테이너 안에서만** 유효하다. IDE 는 호스트에서 도니까 전부 `localhost` 로 바꿔야 한다.

| 키 | `.env` (컨테이너용) | IDE/gradlew 용 |
|---|---|---|
| `DB_HOST` | `mysql` | **`localhost`** |
| `REDIS_HOST` | `redis` | **`localhost`** |
| `MQTT_HOST` | `host.docker.internal` | **`localhost`** |

#### IntelliJ

`Run/Debug Configurations` > 해당 Application > **`Environment variables`** 에 아래를 통째로 붙여넣는다(구분자 `;`).

```
DB_HOST=localhost;DB_PORT=3306;DB_NAME=smartfishtank;DB_USERNAME=sft;DB_PASSWORD=<본인값>;REDIS_HOST=localhost;REDIS_PORT=6379;REDIS_PASSWORD=<본인값>;MQTT_ENABLED=false
```

#### `./gradlew bootRun`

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

### MQTT 로컬 브로커 (선택 — MQTT 작업할 때만)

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

### 트러블슈팅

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

### 스키마 (Flyway)

- 정본: `backend/src/main/resources/db/migration/V1__init.sql`
- 앱 부팅 시 **Spring Flyway 가 자동 migrate** (`ddl-auto=validate`). 별도 마이그레이터 없음.
- **엔티티로 테이블을 만들지 않는다.** 스키마 변경은 마이그레이션 파일 추가로만.

### 배포 (Approach A — 단일 EC2)

Jenkins 가 같은 호스트에서 로컬 compose 로 배포한다. 트리거는 Job UI 의 Poll SCM.

```bash
sudo docker compose up -d --build app    # 앱만 재빌드, 인프라(mysql/redis)는 named volume 으로 보존
```
