# 외부 서비스 인계 문서

## 1. 원칙

- 실제 비밀번호, API 키, SSH 개인키, Firebase 서비스 계정 JSON은 이 문서와 Git 저장소에 기록하지 않는다.
- 운영 인증정보는 담당자가 직접 전달하고, 서비스의 Secret/Credentials 기능 또는 서버의 제한된 파일로 보관한다.
- 인계 시 계정 소유자, 복구 이메일, 결제 주체, 만료일, 권한 수준을 별도 보안 채널로 확인한다.
- 공용 계정보다 개인 계정을 프로젝트·그룹에 초대하는 방식을 우선한다.

## 2. 서비스 목록

| 서비스 | 용도 | 프로젝트에서 사용하는 위치 | 필요한 권한·정보 |
|---|---|---|---|
| SSAFY GitLab | 소스, 이슈 연동, MR | 전체 저장소 | 프로젝트 Developer 이상, 병합 담당자는 Maintainer |
| Jira | Epic·Story·Task 관리 | 커밋·MR의 `S15P11E205-*` 링크 | 프로젝트 접근 권한 |
| Jenkins | `develop`/배포 파이프라인 | 운영 EC2의 배포 작업 | Job 조회·실행 권한, GitLab Credential |
| AWS EC2 | Backend·DB·Redis·Nginx·Mosquitto·MediaMTX 운영 | 운영 서버 | SSH 사용자, 개인키, 보안그룹 권한 |
| Firebase | Android FCM 푸시 | Backend와 Mobile | Firebase 프로젝트 멤버, 서비스 계정 JSON, `google-services.json` |
| Expo/EAS | Android 개발·배포 빌드 | `mobile/app.json`, `mobile/eas.json` | Expo 프로젝트 멤버 |
| Mosquitto | Pico·Jetson·Backend·Mobile MQTT | `infra/mosquitto`, 각 `.env`와 Pico `secrets.py` | 계정, 비밀번호, ACL 관리 권한 |
| MediaMTX | 카메라 RTSP 중계 | Mobile·AI의 영상 URL | 스트림 경로, 서버 설정 접근 권한 |
| SSAFY GMS | 그래프·합사 AI 설명 생성 | Backend LLM 모듈 | `GMS_API_KEY`, 모델·쿼터 확인 권한 |
| Ultralytics image | Jetson AI 실행 기반 이미지 | `ai/Dockerfile` | 공개 이미지 Pull 가능 환경 |

## 3. GitLab

- 저장소: `s15-webmobile3-sub1/S15P11E205`
- 기본 제출 브랜치: `master`
- 개발 통합 브랜치: `develop`
- 권장 흐름: Story 브랜치 → MR → `develop` → 최종 검증 → `master`
- 보호 브랜치 설정과 승인 인원은 GitLab 프로젝트 설정에서 확인한다.
- Personal Access Token을 문서나 원격 URL에 포함하지 않는다.

인계 확인:

- [ ] 신규 담당자가 저장소를 clone할 수 있다.
- [ ] 브랜치 보호 규칙을 볼 수 있다.
- [ ] Pipeline과 Jenkins 연동 상태를 확인할 수 있다.
- [ ] Jira 이슈 링크가 정상적으로 열린다.

## 4. Jenkins

현재 배포는 Jenkins가 빌드 산출물을 `/home/ubuntu/sft-deploy`에 복사하고 서버에서 Docker Compose를 실행하는 구조다.

필요 정보:

- Jenkins URL
- Job 이름과 트리거 브랜치
- GitLab Credential ID
- 배포 대상 서버와 SSH Credential ID
- 배포 스크립트 `/usr/local/bin/sft-deploy.sh`의 관리 주체
- 실패 알림 수신자

주의사항:

- `.env`와 Firebase 서비스 계정 파일은 배포 복사에서 제외한다.
- `--wait`를 사용하여 컨테이너 healthcheck가 통과해야 배포 성공으로 처리한다.
- Jenkins가 사용하는 8080과 애플리케이션 외부 포트 8081을 혼동하지 않는다.

## 5. AWS EC2·Nginx

필요 정보:

- 운영 도메인: `i15e205.p.ssafy.io`
- SSH 사용자와 접속 방법
- 인스턴스 리전·인스턴스 ID
- 보안그룹 인바운드 포트
- `/home/ubuntu/sft-deploy` 소유자와 권한
- Nginx 설정 위치와 적용 명령
- Docker 볼륨 백업 위치

권장 포트 정책:

| 포트 | 용도 | 공개 범위 |
|---:|---|---|
| 80/443 | HTTP/HTTPS | 외부 공개 |
| 8081 | Spring Boot | `127.0.0.1`만 |
| 3306 | MySQL | `127.0.0.1`만 |
| 6379 | Redis | `127.0.0.1`만 |
| 1883 | MQTT TCP | 허용된 장치 IP·계정으로 제한 |
| 9001 | MQTT WebSocket | Mobile 요구 범위만 허용 |
| 8554 | RTSP | 카메라·Jetson 요구 범위만 허용 |

## 6. Firebase FCM

가입·설정 순서:

1. Firebase Console에서 기존 Smart Fish Tank 프로젝트의 멤버로 초대받는다.
2. Android 앱 패키지 `com.smartfishtank.mobile`을 확인한다.
3. Mobile용 `google-services.json`을 받아 `mobile/`에 배치한다.
4. Backend용 서비스 계정 JSON을 발급받아 운영 서버의 `secrets/firebase-sa.json`에 배치한다.
5. `.env`에 `FCM_ENABLED=true`, `FCM_CREDENTIALS_PATH=/app/config/firebase-sa.json`을 설정한다.
6. 파일 소유권과 읽기 권한을 컨테이너 사용자 UID 999 기준으로 확인한다.

주의사항:

- 서비스 계정 JSON은 절대 커밋하지 않는다.
- 키가 노출되면 Firebase Console에서 즉시 폐기하고 재발급한다.
- Expo Go에서는 Android 네이티브 FCM이 제한되므로 development build로 테스트한다.

## 7. Expo/EAS

- 앱 소유자: `mobile/app.json`의 `owner` 확인
- EAS 프로젝트 ID: `mobile/app.json`의 `extra.eas.projectId` 확인
- Android 패키지: `com.smartfishtank.mobile`

인계 순서:

1. Expo 계정으로 로그인한다.
2. 기존 프로젝트의 멤버로 초대받는다.
3. `eas whoami`, `eas project:info`로 연결을 확인한다.
4. `mobile/eas.json`의 profile을 확인한 뒤 빌드한다.

## 8. Mosquitto MQTT

역할별 계정이 서로 다른 ACL을 사용한다.

- Pico: telemetry·device·feeder result 발행, control·feeder 명령 구독
- Backend: telemetry·device·AI 구독, control·feeder 설정·명령 발행
- Jetson: AI·heartbeat 발행
- Mobile: 필요한 실시간 토픽을 WebSocket으로 구독

설정 기준:

- 토픽 계약: `docs/api-spec/mqtt-topic-contract.md`
- ACL 기준: `infra/mosquitto/acl`
- 로컬 브로커: `infra/mosquitto/setup-local-broker.sh`
- 상세 설명: `infra/mosquitto/README.md`

인계 시 계정명, 비밀번호 전달 경로, ACL 적용 명령, 컨테이너 이름과 재시작 명령을 보안 채널로 전달한다. 비밀번호 파일은 Git에 올리지 않는다.

## 9. MediaMTX·영상 스트림

- 역할: 카메라 영상을 RTSP로 받아 Jetson과 Mobile에 중계
- AI 입력: `ai/.env`의 `VIDEO_SOURCE`
- Mobile 입력: `mobile/.env`의 `EXPO_PUBLIC_CAMERA_STREAM_URL`

인계 정보:

- MediaMTX 컨테이너·서비스 이름
- 스트림 경로와 사용 프로토콜
- 카메라 송출 명령
- 방화벽 포트
- 재시작 명령과 로그 확인 방법

영상 URL에 계정·비밀번호가 포함되는 경우 문서에는 `<user>:<password>` 형태로만 적는다.

## 10. SSAFY GMS LLM

- 용도: 그래프 요약과 합사 설명 등 Backend AI 응답
- 설정 변수: `LLM_ENABLED`, `GMS_API_KEY`, `LLM_BASE_URL`, `LLM_MODEL`, timeout·token·temperature 값
- 기본 URL과 기본 모델은 `backend/src/main/resources/application.yml`에서 확인한다.

인계 시 확인:

- API 키 소유자와 만료 여부
- 호출 쿼터와 허용 모델
- 실패 시 `LLM_ENABLED=false`로 서비스 핵심 기능을 유지할 수 있는지
- 사용자 데이터나 민감정보를 프롬프트에 포함하지 않는지

## 11. 인증정보 보관표

| 정보 | 저장 위치 | Git 커밋 |
|---|---|---:|
| Backend `.env` | 운영 서버 배포 디렉터리 | 금지 |
| Firebase 서비스 계정 | 운영 서버 `secrets/firebase-sa.json` | 금지 |
| Mobile `google-services.json` | 빌드 환경의 `mobile/` | 프로젝트 정책 확인 |
| Pico `secrets.py` | Pico 파일시스템·로컬 작업 PC | 금지 |
| Pico `calibration.json` | Pico 파일시스템 | 금지 |
| MQTT password file | Mosquitto 서버 설정 경로 | 금지 |
| SSH 개인키 | 담당자 PC 또는 Credential 저장소 | 금지 |
| Jenkins Credential | Jenkins Credentials | 금지 |
| GMS API Key | 운영 환경변수·Secret 저장소 | 금지 |

## 12. 최종 인계 체크리스트

- [ ] 각 서비스에 최소 2명의 팀원이 접근할 수 있다.
- [ ] 개인 소유 계정만 남아 있지 않다.
- [ ] 결제·쿼터·만료일을 확인했다.
- [ ] 키 재발급 절차를 확인했다.
- [ ] 서버 백업과 DB 복구를 한 번 수행했다.
- [ ] 신규 담당자가 문서만 보고 배포와 시연을 재현했다.
