# Smart Fish Tank 실행·인수인계 자료

이 폴더는 GitLab 저장소를 복제한 뒤 프로젝트를 빌드·배포하고, 외부 서비스를 인계하며, 데이터베이스를 복구하고, 최종 시연을 재현하기 위한 제출 자료를 모은다.

기준 브랜치와 커밋:

- 브랜치: `master`
- 기준 커밋: `5eb19e436f413fa75f17aa92b547d58e210b5ae0`
- 작성일: 2026-08-10

## 파일 목록

| 파일 | 내용 |
|---|---|
| [01-build-deploy.md](01-build-deploy.md) | 개발 환경, 버전, 환경변수, 빌드·배포 절차와 주의사항 |
| [02-external-services.md](02-external-services.md) | GitLab, Jenkins, Firebase, MQTT, 영상, LLM 등 외부 서비스 인계 정보 |
| [03-db-dump-guide.md](03-db-dump-guide.md) | 최신 DB 덤프 생성·검증·복구 방법 |
| [03-create-db-dump.ps1](03-create-db-dump.ps1) | 실행 중인 MySQL 컨테이너에서 제출용 덤프를 생성하는 스크립트 |
| `03-db-dump.sql` | 위 스크립트 실행 후 생성되는 최신 DB 덤프 파일 |
| [04-demo-scenario.md](04-demo-scenario.md) | 화면별 시연 순서, 조작 방법, 기대 결과와 장애 대체 절차 |

## 제출 전 필수 확인

- [ ] 운영 서버에서 OS, Docker, Nginx, Mosquitto, Jenkins 버전을 확인해 `01-build-deploy.md`의 `확인 필요` 항목을 채운다.
- [ ] 팀에서 실제 사용한 IntelliJ, Android Studio, VS Code, Thonny 버전을 채운다.
- [ ] 운영 비밀번호, JWT 키, FCM 서비스 계정 JSON, SSH 키가 포함되지 않았는지 확인한다.
- [ ] 실행 중인 최신 시연용 DB에서 `03-create-db-dump.ps1`을 실행한다.
- [ ] 생성된 `03-db-dump.sql`에서 개인정보, 푸시 토큰, 인증 토큰을 제거하거나 시연용 데이터만 남긴다.
- [ ] 새 환경에서 DB 복구와 전체 시연을 한 번 수행한다.

> 실제 비밀번호와 인증 키는 이 폴더나 Git 저장소에 넣지 않는다. 문서에는 변수명, 발급 방법, 서버의 보관 위치만 기록한다.
