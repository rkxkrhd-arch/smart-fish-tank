# 어항 CRUD 구현 기록 — 스프링 입문자의 첫 도메인 만들기

> **작성** 홍백남준 · **날짜** 2026-07-31
> **작업** `S15P11E205-184` 어항 CRUD — `user`·`tank`·`tank_member` 엔티티 + 조회 API
> **브랜치** `be-feature/S15P11E205-184-tank-crud`

Django 는 써봤지만 **자바·스프링은 처음**이다. 어항 도메인을 바닥부터 만들면서 알게 된 것과, 실제로 막혔던 지점을 정리한다.

---

## 1. 이번에 만든 것

```
com.smartfishtank
├── user/
│   ├── User.java              사용자 엔티티
│   ├── UserStatus.java        ACTIVE / SUSPENDED
│   └── UserRepository.java
└── tank/
    ├── Tank.java              어항 엔티티
    ├── TankSize.java          어항 규격 5종
    ├── TankMember.java        어항 구성원
    ├── TankRepository.java
    ├── TankMemberRepository.java
    ├── TankResponse.java      응답 DTO
    ├── TankService.java       조회 로직 + 권한 검사
    └── TankController.java    GET 2개
```

**동작 확인한 API**

```
GET /api/v1/tanks           내 어항 목록
GET /api/v1/tanks/{tankId}  어항 1건
```

생성·수정·삭제는 다음 단계.

### 진행 방식 — 한 단계씩 켜보면서

한꺼번에 다 만들지 않고 **세 번에 나눠서** 만들었고, 매번 앱을 켜서 확인했다.

```
1단계  엔티티 3개               → 앱 켜짐?  → ddl-auto: validate 통과
2단계  Repository 3개           → 앱 켜짐?  → "Found 8 JPA repository interfaces"
3단계  DTO + Service + Controller → Swagger 로 실제 호출
```

이렇게 하니 **문제가 생겨도 원인이 방금 만든 것으로 좁혀졌다.** 한 번에 다 만들었으면 어디가 틀렸는지 못 찾았을 것이다.

---

## 2. 가장 크게 헷갈렸던 것 — 마이그레이션 방향이 Django 와 반대

Django 습관대로 "엔티티 고치면 DB 가 따라오겠지" 라고 생각했는데 정반대였다.

```
Django       models.py 수정  →  makemigrations  →  DB 가 따라옴   (모델이 정본)
이 프로젝트   SQL 먼저 작성    →  Flyway 적용      →  엔티티가 따라감 (SQL 이 정본)
```

`application.yml` 에 이렇게 걸려 있다.

```yaml
jpa:
  hibernate:
    ddl-auto: validate      # 스키마는 Flyway가 관리, Hibernate는 검증만
```

`validate` = **"엔티티와 실제 테이블이 같은지 검사만 하고, 다르면 앱을 안 띄운다"**

처음엔 불편해 보였는데 **써보니 제일 좋은 안전장치**였다. 필드 이름이나 타입을 하나라도 틀리면 부팅할 때 바로 잡힌다. 런타임까지 안 간다. 그래서 "단계마다 앱 켜보기" 만으로 검증이 됐다.

`-184` 는 테이블이 이미 있는 작업이라 **마이그레이션을 하나도 만들지 않았다.**

---

## 3. 만들면서 알게 된 것

### 3-1. 컬럼명을 일일이 안 써도 된다

```java
@Entity
@Table(name = "tank")
public class Tank {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)  // AUTO_INCREMENT 에 위임
    private Long tankId;      // → tank_id 로 자동 변환

    private Long ownerId;     // → owner_id
}
```

스프링이 **카멜케이스 ↔ 스네이크케이스를 자동 변환**해준다. `@Column(name = "tank_id")` 를 붙일 필요가 없었다.

### 3-2. `@Enumerated(EnumType.STRING)` — 안 붙이면 숫자로 저장된다

```java
@Enumerated(EnumType.STRING)   // 없으면 기본값이 ORDINAL
private TankSize tankSize;
```

**실제 응답으로 확인**

```json
"tankSize": "CUBE_45"
```

이게 없었으면 `1` 이라는 숫자가 저장된다. 숫자로 저장되면 **나중에 enum 중간에 값을 하나 끼워 넣는 순간 기존 데이터가 전부 밀린다.**

Django 의 `TextChoices` 는 알아서 문자열로 저장하는데, 자바는 **직접 지정해야 한다**는 게 차이였다.

### 3-3. `DATE` 와 `DATETIME` 은 자바 타입이 다르다

```sql
setup_date   DATE           →  LocalDate       (시각 없음)
created_at   DATETIME(3)    →  LocalDateTime   (날짜 + 시각)
```

`setup_date` 에 `LocalDateTime` 을 쓰면 `validate` 에서 걸린다. 응답으로 확인했다.

```json
"setupDate":  "2026-07-29"                  ← 날짜만
"createdAt":  "2026-07-29T00:44:42.591"     ← 날짜 + 시각
```

### 3-4. Repository — 메서드 이름만 쓰면 SQL 이 만들어진다

이게 제일 신기했다. **인터페이스에 이름만 선언하면 구현체를 스프링이 만들어준다.**

```java
public interface TankMemberRepository extends JpaRepository<TankMember, Long> {

    List<TankMember> findByUserId(Long userId);
    // → SELECT * FROM tank_member WHERE user_id = ?

    boolean existsByTankIdAndUserId(Long tankId, Long userId);
    // → SELECT EXISTS(SELECT 1 FROM tank_member WHERE tank_id = ? AND user_id = ?)
}
```

`extends JpaRepository<Tank, Long>` 한 줄만 써도 `save`, `findById`, `delete`, `findAll` 이 전부 생긴다. **Django 의 `Model.objects` 를 직접 선언하는 셈**이다.

| 스프링 | Django |
|---|---|
| `save(tank)` | `tank.save()` |
| `findById(1L)` | `Tank.objects.get(pk=1)` |
| `existsById(1L)` | `Tank.objects.filter(pk=1).exists()` |
| `findByUserId(1L)` | `TankMember.objects.filter(user_id=1)` |

**주의**: 메서드 이름 안의 필드명은 **DB 컬럼명이 아니라 자바 필드명**이다.
`findByUser_id` ❌ / `findByUserId` ✅ — 오타를 내면 부팅할 때 `No property 'xxx' found for type` 로 알려준다.

### 3-5. 엔티티를 그대로 응답하면 안 되는 이유

처음엔 "왜 DTO 를 또 만들지?" 싶었는데 이유가 명확했다.

`User` 엔티티를 그대로 내보내면 **`passwordHash` 까지 응답에 나간다.** 그래서 내보낼 것만 골라 담는 그릇을 따로 만든다. Django 의 `Serializer` 와 같은 역할이다.

```java
public record TankResponse(Long tankId, Long ownerId, String name, ...) {
    public static TankResponse from(Tank tank) {
        return new TankResponse(tank.getTankId(), tank.getOwnerId(), ...);
    }
}
```

`record` 는 값만 담는 불변 객체다. Django 의 `@dataclass(frozen=True)` 와 같다.

### 3-6. 권한 검사 — 이게 없으면 남의 어항이 보인다

이번 작업에서 **가장 중요하다고 배운 부분**이다.

```java
private void verifyMember(Long tankId, Long userId) {
    if (!tankMemberRepository.existsByTankIdAndUserId(tankId, userId)) {
        throw new BusinessException(ErrorCode.TANK_FORBIDDEN);
    }
}
```

이게 없으면 주소의 **숫자만 바꿔서 남의 데이터를 조회**할 수 있다. 직접 호출해서 확인했다.

| 요청 | 결과 |
|---|---|
| `GET /tanks/1` + `X-User-Id: 1` (내 어항) | `200` + 데이터 |
| `GET /tanks/1` + **`X-User-Id: 999`** (남) | **`403` T002** |
| `GET /tanks/99999` (없는 어항) | `404` T001 |
| `GET /tanks` + `X-User-Id: 999` (소속 없음) | `200` + `[]` |

**모든 메서드 맨 앞에서** 호출해야 한다. 뒤로 미루면 남의 데이터가 존재하는지 여부가 노출된다.

### 3-7. 권한 기준은 `tank.owner_id` 가 아니라 `tank_member`

`tank` 테이블에 `owner_id` 가 있는데도 그걸로 검사하지 않는다. 이유가 있었다.

```
alert.tank_id → tank_member → user → push_token → FCM
                ▲ 알림 수신자를 찾는 쿼리가 tank_member 만 조인한다
```

소유권이 `tank.owner_id` 와 `tank_member` 두 곳에 중복돼 있는데(통합은 발표 후로 미룸), **조회·권한 검사는 `tank_member` 로 통일**하기로 팀에서 정했다. 알림 쪽과 기준을 맞추기 위해서다.

### 3-8. 공통 응답·예외 처리는 이미 만들어져 있었다

```java
throw new BusinessException(ErrorCode.TANK_NOT_FOUND);
```

`ErrorCode` 에 HTTP 상태·코드·메시지가 묶여 있고, `GlobalExceptionHandler` 가 자동으로 JSON 으로 바꿔준다. **Controller 에 try-catch 를 하나도 안 썼다.**

```json
{ "success": false, "error": { "code": "T002", "message": "해당 어항에 대한 권한이 없습니다." } }
```

`TANK_NOT_FOUND`, `TANK_FORBIDDEN` 은 이전 작업자가 이미 정의해둬서 그대로 썼다.

---

## 4. 막혔던 것과 해결한 방법

오늘 시간을 가장 많이 쓴 건 코드가 아니라 **환경 문제**였다.

### 4-1. 🔴 `명령줄이 너무 깁니다` — IntelliJ 실행이 아예 안 됨

```
'SmartFishTankApplication' 실행 오류. 명령줄이 너무 깁니다.
```

**원인**: `git pull` 로 받은 커밋에 FCM 의존성이 추가돼 있었다.

```gradle
implementation 'com.google.firebase:firebase-admin:9.10.0'
```

이 하나가 google/grpc 계열 jar 를 **23개** 끌고 온다. 그만큼 클래스패스 문자열이 길어져 **Windows 명령줄 32KB 한도를 넘었다.** pull 전에는 되던 게 pull 후에 안 된 이유다.

**해결**: 실행 구성 → `옵션 수정(Modify options)` → `명령줄 단축(Shorten command line)` → **`@argfile (Java 9+)`**

클래스패스를 명령줄에 나열하지 않고 파일에 적어서 넘기는 방식이다. 성공하면 실행 명령이 이렇게 바뀐다.

```
java.exe ... @C:\Users\...\Temp\idea_arg_file215314370 com.smartfishtank.SmartFishTankApplication
```

> Windows 를 쓰는 팀원은 이 pull 이후 전원 같은 문제를 겪는다.

### 4-2. 🔴 `Connection refused` — `localhost` 가 IPv6 로 풀렸다

```
Caused by: java.net.ConnectException: Connection refused: getsockopt
```

MySQL 은 멀쩡히 떠 있는데 접속이 안 됐다. 확인해보니:

```
localhost  →  ::1        (IPv6)   ← 이쪽으로 먼저 감
localhost  →  127.0.0.1  (IPv4)
```

`docker-compose.yml` 이 MySQL 을 **IPv4 에만** 묶어놨다.

```yaml
ports: ["127.0.0.1:${MYSQL_PORT:-3306}:3306"]
```

`[::1]:3306` 에는 아무도 없어서 거부당한 것이다. 직접 확인했다.

```
127.0.0.1 :3306   연결 성공 ✅
::1       :3306   연결 실패 ❌
```

**해결**: 환경변수를 `DB_HOST=localhost` 가 아니라 **`DB_HOST=127.0.0.1`** 로. 이름 해석 단계를 없애면 IPv6 로 갈 여지가 없다.

### 4-3. 🔴 MySQL 컨테이너가 죽어 있었다 — 폴더 이름을 바꿔서

```
sft-mysql  Exited (127)
```

`docker inspect` 로 보니 에러 메시지에 **옛 경로**가 박혀 있었다.

```
error mounting ".../Desktop/AIOT/S15P11E205/infra/mysql/my.cnf"
                          ^^^^ 지금은 "AIOT dev" 로 바뀐 경로
not a directory: Check if the specified host path exists
```

컨테이너를 만들 때의 경로가 **컨테이너 정의에 그대로 저장**되는데, 그 뒤에 프로젝트 폴더 이름을 바꿔서 경로가 사라진 것이다.

**해결**

```bash
docker compose up -d --force-recreate mysql
```

⚠️ **`docker compose down -v` 를 쓰면 안 된다.** `-v` 가 DB 데이터 볼륨까지 지운다.

**여기서 배운 것 — 컨테이너와 볼륨은 별개다**

| | 컨테이너 | 볼륨 |
|---|---|---|
| 정체 | 프로그램이 도는 껍데기 | 데이터 저장소 |
| Django 로 치면 | `runserver` 프로세스 | `db.sqlite3` 파일 |
| 폴더 이름 바꾸면 | bind mount 는 깨짐 | 무관 (Docker 내부에 있음) |

그래서 `my.cnf`(bind mount)는 깨졌지만 **DB 데이터(named volume)는 멀쩡**했다. 컨테이너가 죽은 상태에서도 볼륨을 열어 테이블 24개가 살아있는 걸 확인했다.

### 4-4. Flyway `out-of-order` — 번호가 낮은 마이그레이션이 늦게 들어옴

pull 후 앱을 켜니 로그에 이렇게 나왔다.

```
Migrating schema `smartfishtank` to version "2 - freshwater level and demo seed" [out of order]
```

내 DB 에는 `V1, V3, V4` 만 적용돼 있었다. 내 브랜치에 `V2` 가 없던 시절에 DB 를 만들었기 때문이다. 나중에 pull 로 `V2` 가 들어왔는데 **번호가 이미 적용된 V3·V4 보다 낮다.**

```yaml
flyway:
  out-of-order: true    # 번호가 낮은 마이그레이션이 뒤늦게 머지돼도 적용한다
```

이 설정이 없었으면 부팅이 막혔을 것이다. 팀에서 브랜치 병렬 작업 때문에 켜둔 것이었다.

그리고 `V2` 가 적용되면서 **`tank_member` 가 0행 → 1행**이 됐다. 이게 없었으면 데모 어항에 알림이 안 갔을 것이다.

### 4-5. `git pull` 이 거부됨 — 로컬 확인용 코드 때문

```
error: Your local changes to the following files would be overwritten by merge:
        backend/.../SecurityConfig.java
```

`demo.html` 을 보려고 `SecurityConfig` 에 한 줄 넣어둔 상태였는데, 팀원이 FCM 작업으로 **같은 위치**를 고쳤다.

```java
// 팀원이 추가
+ "/api/v1/push-tokens",
+ "/api/v1/push-tokens/**",

// 내가 추가 (커밋 안 함)
+ "/demo.html",
```

**해결**: 커밋하지 않을 변경이니 되돌리고 pull 한다.

```bash
git restore backend/src/main/java/com/smartfishtank/common/config/SecurityConfig.java
git pull origin develop
```

**배운 것**: 커밋하지 않을 로컬 변경은 **pull 을 막는다.** 추적되는 파일이라 `.gitignore` 로도 못 막는다.

### 4-6. MR 머지 결과가 예상과 달랐다 — squash

`S15P11E205-122` MR 을 머지했더니 커밋 2개가 **1개로 합쳐졌다.**

```
합치기 전  [be-feature] 어종 도감 시드 전환
          [be-feature] 대표 어종 추가
합친 후    88efc48  (하나로)
```

팀 컨벤션이 "병합 시 **Squash commits 체크**" 였다. 그래서 로컬 브랜치를 지울 때 `git branch -d` 가 **"머지 안 됨"** 이라며 거부했다 — SHA 가 바뀌었기 때문이다. 내용이 develop 에 있는 걸 확인하고 `-D` 로 지웠다.

---

## 5. 실수할 뻔한 것

### 문서를 그대로 믿었다가 틀릴 뻔함

할당 문서에 `tank_member` 가 **복합 PK** 라고 적혀 있었다.

```
tank_member  tank_id(FK) · user_id(FK)   ← 복합 PK
```

실제 `V1__init.sql` 을 열어보니 달랐다.

```sql
CREATE TABLE tank_member (
  id  BIGINT NOT NULL AUTO_INCREMENT,       ← 단독 PK 가 따로 있음
  ...
  PRIMARY KEY (id),
  UNIQUE KEY uq_member (tank_id, user_id)   ← 중복은 UNIQUE 로 막음
)
```

문서대로 `@EmbeddedId` 로 만들었으면 `ddl-auto: validate` 에서 부팅이 실패했을 것이다.

**교훈: 문서보다 실제 DDL 을 먼저 본다.**

---

## 6. 검증하는 법 (내가 쓴 순서)

### 앱 부팅으로 확인

IntelliJ **■ 정지 → ▶ 실행** 후, `실행` 창에서 `Ctrl+F` 로 검색.

| 검색어 | 확인 내용 |
|---|---|
| `Started Smart` | 부팅 성공 |
| `Found ` | Repository 개수 (3개 추가 → 5에서 8로) |
| `Schema-validation` | 엔티티 ↔ 컬럼 불일치 (나오면 실패) |
| `No property` | Repository 메서드 이름 오타 (나오면 실패) |

### Swagger 로 API 확인

```
http://localhost:8080/swagger-ui.html
```

`tank-controller` → API 클릭 → `Try it out` → `X-User-Id` 에 `1` → `Execute`

**꼭 해봐야 할 4가지**: 정상(200) / 남의 것(403) / 없는 id(404) / 빈 목록(200 + `[]`)

---

## 7. 다음에 할 것

```
□ 4단계  어항 생성 API (POST)
          └ tank 와 tank_member 를 한 트랜잭션으로 같이 저장 (안 하면 알림이 안 감)
□ 5단계  수정(PATCH) · 삭제(DELETE)
□ 6단계  단위 테스트 — "생성 시 tank_member 가 함께 만들어진다"

이후    S15P11E205-185  합사 판정 API
        S15P11E205-190  알림 설정 API
        S15P11E205-192  로그인 (후순위)
```

### 다음 작업 때 쓸 순서

```
0. V1__init.sql 에서 테이블 확인 (컬럼명·타입·ENUM·PK)   ← 문서 말고 DDL
1. Entity        → 앱 켜서 Started 확인
2. Repository    → 앱 켜서 Found N 확인
3. DTO (record + from())
4. Service       → 권한 검사를 맨 앞에
5. Controller    → 얇게, ApiResponse 로 감싸기
6. Swagger 로 4가지 경우 테스트
```

---

## 참고 — 막히면 볼 곳

**`com.smartfishtank.livestock`** 패키지. 사육 생물 CRUD 가 4개 API 전부 구현된 완성품이고, 주석에 왜 그렇게 했는지가 적혀 있다. 이번에도 계속 그걸 보면서 만들었다.
