# DB 덤프 생성·복구 가이드

## 현재 상태

이 문서를 작성한 PC에서는 Docker Desktop이 실행 중이지 않고 루트 `.env`도 없어 실제 최신 DB 덤프를 생성하지 못했다. `03-db-dump.sql`이라는 빈 파일이나 가짜 덤프를 제출하지 않는다.

운영 서버 또는 최신 시연 데이터가 들어 있는 PC에서 `03-create-db-dump.ps1`을 실행하면 이 폴더에 `03-db-dump.sql`이 생성된다.

## 생성 전 확인

- [ ] 최신 `master` 소스인지 확인한다.
- [ ] 루트 `.env`가 있고 MySQL 관련 값이 채워져 있다.
- [ ] Docker Engine과 `sft-mysql` 컨테이너가 실행 중이다.
- [ ] 시연에 필요하지 않은 실제 사용자 개인정보를 제거했다.
- [ ] Push Token, Refresh Token, 인증 토큰을 제거했다.

## Windows PowerShell에서 생성

프로젝트 루트에서 실행한다.

```powershell
powershell -ExecutionPolicy Bypass -File .\exec\03-create-db-dump.ps1
```

성공 시 다음 파일이 생성된다.

```text
exec/03-db-dump.sql
```

## Linux 서버에서 직접 생성

```bash
cd /home/ubuntu/sft-deploy
docker compose exec -T mysql sh -lc \
  'mysqldump -uroot -p"$MYSQL_ROOT_PASSWORD" --single-transaction --routines --triggers --events --set-gtid-purged=OFF "$MYSQL_DATABASE"' \
  > /tmp/03-db-dump.sql
```

생성된 파일을 안전한 경로로 내려받고 `exec/03-db-dump.sql`로 배치한다. 명령 기록에 비밀번호를 직접 적지 않는다.

## 덤프 검증

```powershell
Get-Item .\exec\03-db-dump.sql
Select-String -Path .\exec\03-db-dump.sql -Pattern 'CREATE TABLE' -Quiet
Select-String -Path .\exec\03-db-dump.sql -Pattern 'Dump completed' -Quiet
```

다음을 사람이 추가로 확인한다.

- `CREATE DATABASE` 또는 `USE smartfishtank` 여부
- 핵심 테이블의 `CREATE TABLE` 존재 여부
- Flyway 이력 테이블 포함 여부
- 시연용 어항·어종·설정 데이터 포함 여부
- 개인정보·토큰·비밀번호가 없는지

## 복구 시험

운영 DB에 바로 복원하지 않는다. 별도 테스트 DB에서 검증한다.

```bash
docker exec -i sft-mysql mysql -uroot -p smartfishtank_restore_test < exec/03-db-dump.sql
```

위 예시는 테스트 DB가 생성되어 있고 비밀번호 입력 방법이 준비된 환경에서 사용한다. 운영 데이터가 있는 DB에 덮어쓰지 않는다.

복구 후 Backend를 테스트 DB에 연결해 다음을 확인한다.

1. Flyway validation 통과
2. 로그인·어항 조회 성공
3. 최신 센서 데이터 조회 성공
4. 그래프·알림·급여 설정 조회 성공
5. 테이블 문자셋과 시간대가 정상인지 확인

## Flyway와의 관계

- 초기 스키마와 변경 이력: `backend/src/main/resources/db/migration`
- 최신 덤프: 해당 마이그레이션이 모두 적용된 DB의 스키마와 시연 데이터
- 신규 환경은 Flyway만으로도 빈 DB를 구축할 수 있지만, 제출 요구사항의 “DB 덤프 최신본”은 별도 SQL 파일로 제공한다.
