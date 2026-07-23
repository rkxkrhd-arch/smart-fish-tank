# SmartFishTank

해수어항 IoT 모니터링 — 백엔드 / 인프라.

## 로컬 개발환경 (Docker Compose)

사전 요구: Docker · Docker Compose.

```bash
# 1) 환경변수 준비 (최초 1회)
cp .env.example .env          # 비밀번호 등 값 채우기

# 2) 전체 기동 — mysql·redis 가 뜨고, app 부팅 시 Spring Flyway 가 V1 스키마를 자동 적용
docker compose up -d

# (앱 없이) 인프라만 먼저 띄우려면
docker compose up -d mysql redis
```

- **MySQL** `127.0.0.1:3306` · **Redis** `127.0.0.1:6379` — 외부 비공개, 컨테이너 네트워크 내부(서비스명 `mysql`/`redis`)로 접속
- **App** `127.0.0.1:8081` → 컨테이너 8080 (nginx 가 `/api` 프록시; 8080 은 Jenkins 점유)
- **MQTT** 는 compose 밖 — HW팀이 호스트 1883(smart-fish-mosquitto) 운영, 앱은 `host.docker.internal:1883` 접속

## 스키마 (Flyway)

- 정본: `backend/src/main/resources/db/migration/V1__init.sql`
- 앱 부팅 시 **Spring Flyway 가 자동 migrate** (`ddl-auto=validate`). 별도 마이그레이터 없음.

## 배포 (Approach A — 단일 EC2)

Jenkins 가 같은 호스트에서 로컬 compose 로 배포한다.

```bash
sudo docker compose up -d --build app    # 앱만 재빌드, 인프라(mysql/redis)는 named volume 으로 보존
```
