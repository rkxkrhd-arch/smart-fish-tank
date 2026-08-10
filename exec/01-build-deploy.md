# 빌드 및 배포 가이드

## 1. 시스템 구성

```text
Mobile App (Expo/React Native)
        |
        | HTTP API / MQTT WebSocket / RTSP
        v
Nginx :80
        |
        v
Spring Boot :8081 -> container :8080
        |-- MySQL 8.0
        |-- Redis 7
        |-- Mosquitto MQTT :1883/:9001 (별도 운영)
        |-- Firebase FCM
        `-- SSAFY GMS LLM

Pico 2 W -- MQTT --> Mosquitto --> Backend/Mobile
Jetson    -- MQTT --> Mosquitto --> Backend
Camera    -- RTSP --> MediaMTX  --> Mobile/Jetson
```

## 2. 제품과 버전

### 저장소에서 확정되는 버전

| 구분 | 제품·버전 | 근거 파일 |
|---|---|---|
| JVM/JDK | Eclipse Temurin JDK 21 | `backend/Dockerfile`, `backend/build.gradle` |
| Backend | Spring Boot 3.5.3 | `backend/build.gradle` |
| Build | Gradle 8.14.3 | `backend/gradle/wrapper/gradle-wrapper.properties` |
| Database | MySQL 8.0 | `docker-compose.yml` |
| Cache | Redis 7 Alpine | `docker-compose.yml` |
| Mobile | Expo 54.0.35 | `mobile/package.json` |
| UI Runtime | React 19.1.0, React Native 0.81.5 | `mobile/package.json` |
| Language | TypeScript 5.9.2 | `mobile/package.json` |
| MQTT Client | mqtt.js 5.15.2, Eclipse Paho MQTT 2.x | `mobile/package.json`, `ai/requirements.txt` |
| AI container | Ultralytics Jetson JetPack 6 이미지 | `ai/Dockerfile` |
| Firmware | Raspberry Pi Pico 2 W, MicroPython | `smartFishTank_HW/README.md` |

### 운영 서버 또는 팀 PC에서 확인 후 기입할 버전

| 구분 | 최종 기입 값 | 확인 명령·위치 |
|---|---|---|
| 운영체제 | `확인 필요` | `lsb_release -a` 또는 `cat /etc/os-release` |
| Docker Engine | `확인 필요` | `docker --version` |
| Docker Compose | `확인 필요` | `docker compose version` |
| Nginx | `확인 필요` | `nginx -v` |
| Mosquitto | `확인 필요` | `mosquitto -h` 첫 줄 또는 컨테이너 이미지 태그 |
| Jenkins | `확인 필요` | Jenkins 관리 화면의 System Information |
| JetPack/CUDA | `확인 필요` | Jetson의 `/etc/nv_tegra_release`, `nvcc --version` |
| MicroPython | `확인 필요` | Pico REPL에서 `sys.version` |
| IntelliJ IDEA | `확인 필요` | Help → About |
| Android Studio | `확인 필요` | Help → About |
| VS Code | `확인 필요` | Help → About |
| Thonny | `확인 필요` | Help → About Thonny |

## 3. 프로젝트 복제

```bash
git clone https://lab.ssafy.com/s15-webmobile3-sub1/S15P11E205.git
cd S15P11E205
git switch master
git pull --ff-only origin master
```

## 4. 환경변수 준비

```bash
cp .env.example .env
cp mobile/.env.example mobile/.env
cp ai/.env.example ai/.env
cp smartFishTank_HW/secrets.example.py smartFishTank_HW/secrets.py
```

Windows PowerShell에서는 다음을 사용한다.

```powershell
Copy-Item .env.example .env
Copy-Item mobile/.env.example mobile/.env
Copy-Item ai/.env.example ai/.env
Copy-Item smartFishTank_HW/secrets.example.py smartFishTank_HW/secrets.py
```

### Backend·인프라 환경변수

| 변수 | 필수 | 내용 | 예시·주의사항 |
|---|---:|---|---|
| `MYSQL_ROOT_PASSWORD` | Y | MySQL 관리자 비밀번호 | 실제 값은 저장소에 커밋하지 않음 |
| `MYSQL_DATABASE` | Y | 생성할 DB 이름 | `smartfishtank` |
| `MYSQL_USER` | Y | 일반 DB 계정 | `sft` |
| `MYSQL_PASSWORD` | Y | 일반 DB 계정 비밀번호 | `DB_PASSWORD`와 동일하게 설정 |
| `MYSQL_PORT` | N | 호스트 DB 포트 | 기본 `3306` |
| `DB_HOST` | Y | Spring의 DB 호스트 | Compose는 `mysql`, IDE는 `localhost` |
| `DB_PORT` | Y | Spring의 DB 포트 | 기본 `3306` |
| `DB_NAME` | Y | Spring의 DB 이름 | `MYSQL_DATABASE`와 동일 |
| `DB_USERNAME` | Y | Spring의 DB 계정 | `MYSQL_USER`와 동일 |
| `DB_PASSWORD` | Y | Spring의 DB 비밀번호 | `MYSQL_PASSWORD`와 동일 |
| `REDIS_HOST` | Y | Redis 호스트 | Compose는 `redis`, IDE는 `localhost` |
| `REDIS_PORT` | N | Redis 포트 | 기본 `6379` |
| `REDIS_PASSWORD` | Y | Redis 비밀번호 | 실제 값은 커밋하지 않음 |
| `MQTT_HOST` | Y | Mosquitto 주소 | 컨테이너에서는 `host.docker.internal` |
| `MQTT_PORT` | N | MQTT TCP 포트 | 기본 `1883` |
| `MQTT_USERNAME` | Y | Backend MQTT 계정 | 서버 ACL과 일치해야 함 |
| `MQTT_PASSWORD` | Y | Backend MQTT 비밀번호 | 실제 값은 커밋하지 않음 |
| `MQTT_CLIENT_ID` | Y | MQTT Client ID | 다른 클라이언트와 중복 금지 |
| `MQTT_ENABLED` | N | MQTT 사용 여부 | 브로커 없는 로컬 개발은 `false` |
| `MQTT_CONTROL_CONFIG_ENABLED` | N | 자동제어 설정 발행 여부 | 실장 테스트 시 설정 확인 |
| `JWT_SECRET` | Y | JWT 서명 키 | 운영에서는 32바이트 이상의 별도 키 사용 |
| `JWT_ACCESS_TTL` | N | Access Token 수명(초) | 기본 `1800` |
| `JWT_REFRESH_TTL` | N | Refresh Token 수명(초) | 기본 `1209600` |
| `DEVICE_API_KEY` | Y | 장치용 API 인증 키 | 실제 값은 커밋하지 않음 |
| `APP_PORT` | N | 호스트 애플리케이션 포트 | 기본 `8081` |
| `FCM_ENABLED` | N | Firebase 푸시 사용 여부 | 서비스 계정 파일 준비 후 활성화 |
| `FCM_CREDENTIALS_PATH` | 조건부 | FCM 서비스 계정 JSON 경로 | 컨테이너는 `/app/config/firebase-sa.json` |
| `LLM_ENABLED` | N | GMS LLM 사용 여부 | 키 준비 전 `false` |
| `GMS_API_KEY` | 조건부 | SSAFY GMS API 키 | 실제 값은 커밋하지 않음 |

### Mobile 환경변수

| 변수 | 내용 |
|---|---|
| `EXPO_PUBLIC_API_BASE_URL` | Backend API 기본 URL |
| `EXPO_PUBLIC_CAMERA_STREAM_URL` | 카메라 RTSP/HLS/WebRTC 화면 주소 |
| `EXPO_PUBLIC_MQTT_WS_URL` | MQTT WebSocket 주소 |
| `EXPO_PUBLIC_MQTT_USERNAME` | Mobile MQTT 계정 |
| `EXPO_PUBLIC_MQTT_PASSWORD` | Mobile MQTT 비밀번호 |

`EXPO_PUBLIC_` 변수는 앱 번들에서 확인될 수 있으므로 관리자 권한 계정이나 서버 비밀키를 넣지 않는다.

### AI 환경변수

주요 변수는 `TANK_ID`, `TANK_KEY`, MQTT 접속값, `VIDEO_SOURCE`, `MODEL_PATH`, `MODEL_NAME`, 추론 FPS와 활동량 판정 임계값이다. 전체 목록은 `ai/.env.example`을 기준으로 작성한다.

### Pico 2 W 설정

`smartFishTank_HW/secrets.py`에 Wi-Fi와 MQTT 접속값을 입력한다. 실제 파일은 커밋하지 않는다. 센서 보정값은 장치의 `calibration.json`에 저장하며 저장소에는 `calibration.example.json`만 둔다.

## 5. Backend 빌드와 테스트

Linux/macOS:

```bash
cd backend
./gradlew clean test
./gradlew clean bootJar
cd ..
```

Windows:

```powershell
Set-Location backend
.\gradlew.bat clean test
.\gradlew.bat clean bootJar
Set-Location ..
```

배포 Dockerfile은 `bootJar -x test`로 이미지를 만들기 때문에 배포 전에 위 테스트를 별도로 통과시킨다.

## 6. 로컬 전체 실행

```bash
docker compose up -d mysql redis
docker compose up -d --build --wait app
docker compose ps
docker compose logs --tail=200 app
```

확인 주소:

- Health: `http://localhost:8081/actuator/health`
- Swagger UI: `http://localhost:8081/swagger-ui.html`
- MySQL: `127.0.0.1:3306`
- Redis: `127.0.0.1:6379`

DB 스키마는 Backend 기동 시 Flyway가 `backend/src/main/resources/db/migration`을 순서대로 적용한다. Hibernate는 `ddl-auto=validate`이므로 스키마 불일치가 있으면 기동이 실패한다.

## 7. Mobile 실행

```bash
cd mobile
npm install
npm start
```

FCM을 포함한 Android 개발 빌드:

```bash
npx expo prebuild --platform android
npx expo run:android
```

`mobile/google-services.json`은 Firebase Console에서 내려받아 로컬에 배치한다. 서비스 계정 키와는 다른 파일이지만 프로젝트 설정 파일이므로 배포 대상과 패키지명 `com.smartfishtank.mobile`이 일치해야 한다.

## 8. AI 실행

Jetson에서 모델을 `ai/models/best.pt`에 배치하고 다음을 실행한다.

```bash
cd ai
docker compose up -d --build
docker compose logs -f vision
```

Jetson용 CUDA, PyTorch, Ultralytics, OpenCV는 JetPack 6 기반 이미지가 제공한다. 일반 PC용 이미지로 바꾸면 GPU 가속이 동작하지 않을 수 있다.

## 9. Pico 2 W 배포

1. Pico 2 W에 프로젝트의 `smartFishTank_HW/` 실행 파일과 `drivers/`를 업로드한다.
2. 장치별 `secrets.py`와 보정 완료된 `calibration.json`을 추가한다.
3. `boot.py`와 `main.py`가 루트에 있는지 확인한다.
4. 실장 전에는 DRY RUN 설정으로 센싱, MQTT, 자동제어 판단 로그를 확인한다.
5. 실장 시 외부 액추에이터 전원과 Pico GND를 공통으로 연결한다.

상세 내용은 `smartFishTank_HW/README.md`와 `smartFishTank_HW/docs/pico-pinmap.md`를 참고한다.

## 10. 운영 배포

현재 배포 구조는 Jenkins가 산출물을 서버의 `/home/ubuntu/sft-deploy`로 복사한 뒤 다음 명령을 수행하는 방식이다.

```bash
cd /home/ubuntu/sft-deploy
sudo docker compose up -d --build --wait app
sudo docker compose ps
sudo docker compose logs --tail=200 app
```

수동 배포 전에 다음을 확인한다.

- 서버의 `.env`를 덮어쓰지 않는다.
- `secrets/firebase-sa.json`을 저장소에서 복사하지 않는다.
- 해당 JSON은 컨테이너 사용자 UID 999가 읽을 수 있어야 한다.
- MySQL과 Redis 볼륨을 삭제하거나 다시 만들지 않는다.
- `docker compose down -v`를 실행하지 않는다.
- MQTT와 MediaMTX는 이 Compose 외부에서 운영되므로 재시작 대상에 포함하지 않는다.
- 애플리케이션 포트 `8081`은 외부 공개하지 않고 Nginx를 통해 접근한다.

## 11. 배포 검증

```bash
curl -f http://127.0.0.1:8081/actuator/health
docker compose ps
docker compose logs --tail=200 app
```

추가 검증:

1. 로그인과 어항 조회 API가 정상인지 확인한다.
2. Pico telemetry가 MQTT 브로커에 들어오는지 확인한다.
3. Backend가 telemetry를 DB에 저장하는지 확인한다.
4. Mobile에서 최신 센서값과 그래프가 표시되는지 확인한다.
5. 자동제어 설정과 급여 설정이 Pico에 전달되는지 확인한다.
6. FCM 테스트 알림이 실제 기기에 도착하는지 확인한다.

## 12. 자주 발생하는 문제

| 증상 | 원인 | 조치 |
|---|---|---|
| `Failed to calculate javaCompiler` | JRE만 설치됨 | JDK 21 설치 후 `javac -version` 확인 |
| `.env not found` | 루트 `.env` 없음 | `.env.example`을 복사하고 실제 값 입력 |
| MySQL 초기화 실패 | 비밀번호 변수가 비어 있음 | `.env`의 MySQL 변수를 모두 설정 |
| IDE에서 DB 연결 실패 | `DB_HOST=mysql` 사용 | IDE 실행은 `localhost` 사용 |
| MQTT `Not authorized` | 계정·ACL 불일치 | Mosquitto 계정과 ACL 확인 |
| MQTT 연결이 반복 종료 | Client ID 중복 | 클라이언트별 고유 ID 사용 |
| FCM이 조용히 비활성화 | 서비스 계정 파일 없음·권한 오류 | 경로, 볼륨 마운트, UID 999 읽기 권한 확인 |
| 배포는 성공했지만 앱이 재시작 반복 | Flyway 또는 스키마 검증 실패 | app 로그와 Flyway 이력 확인 |
