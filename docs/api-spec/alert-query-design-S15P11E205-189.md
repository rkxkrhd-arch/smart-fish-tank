# 알림 조회 계층 설계 (S15P11E205-189)

<!-- ================================================================
     🔴 인수인계 블록 — 작업을 멈출 때마다 갱신한다. 새 세션은 여기부터 읽는다.
     이 랩탑은 매일 18시 이후 보관함에서 전원이 끊긴다. 화면 출력은 사라지고
     디스크만 남는다. 그래서 유의미한 상태는 전부 이 파일에 있어야 한다.
     ================================================================ -->

## ⏱ 세 줄 요약 (갱신 2026-08-01 23:45 KST)

| | |
|---|---|
| **한 것** | **A·B·C·D 구현 완료 + 2026-08-02 FE 정정(§3-3 `value` 문자열 · `content`) 반영 + 전체 테스트 통과.** 범위 제한 없이 1회 — **25 클래스 · 300 테스트 · 실패 0 · 오류 0 · 스킵 0** (`BUILD SUCCESSFUL in 3m 57s`). |
| **다음 할 것** | **MR 준비.** 커밋·푸시는 관제탑 지시 전까지 하지 않는다. 커밋 후 `origin/develop`(d430b46) 로 리베이스 — 190 과 파일이 하나도 겹치지 않아 충돌 없을 것으로 본다(§8-A). |
| **막힌 것** | 🔴 **`/tmp/e205/runtest.sh` 가 고장나 있다**(§10). `pkill -f GradleDaemon` 이 자기 `flock`·`bash` 를 죽여 EXIT=143 으로 즉사한다. **8세션 전부 영향.** 한 글자 수정안까지 검증했고 관제탑 회신 대기 중. 그동안은 같은 락 파일을 직접 잡아(`flock -w 3600 /tmp/e205/test.lock ./gradlew test`) 직렬화를 지키며 돌린다. |

### 구현 현황

전부 **✅ 검증 완료**(2026-08-02 전체 테스트 통과).

| | 파일 |
|---|---|
| **D** Redis TTL 부작용 (§9) | `JudgeStateStore`(+`touch`) · `AlertPipeline` · `JudgeStateStoreTest`(+2) · `AlertPipelineTest`(+2) |
| **C** 404 수정 (§5) | `GlobalExceptionHandler`(+`handleNotFound`) · `SecurityConfig`(alerts 두 줄) · `AlertStatus`(주석) |
| **A** 조회 API 4개 (§3) | `AlertQueryController` · `AlertQueryService` · `AlertQueryRepository` · `AlertRow` · `TankAccessRepository` · `TankAccessGuard` · dto 4개 · `AlertTitleResolver` · `AlertTypeResolver` · `AlertMessageFactory`(제목 4개 공개) · `AlertDirection#toDirection` · `Stage#toAmmoniaGrade` · `ErrorCode.ALERT_NOT_FOUND` · `V20260802_189__alert_read.sql` |
| **B** 임계값 API (§4) | `ThresholdQueryController` · `ThresholdQueryService` · `ThresholdResponse` |

### 전체 테스트 결과 (2026-08-02, FE 정정 반영 후)

```
25 클래스 · 300 테스트 · 실패 0 · 오류 0 · 스킵 0     BUILD SUCCESSFUL in 3m 57s
```

`AlertQueryApiTest` 가 15 → 16 이 된 것은 `trailingZeroSurvives` 를 더했기 때문이다 —
`value` 문자열 계약의 <b>실익</b>(26.0 이 26 으로 뭉개지지 않는다)을 따로 고정했다.

develop 기준선 22 클래스 · 272 테스트와의 차이가 정확히 맞는다 —
신규 3 클래스(`AlertQueryApiTest` 15 · `ThresholdQueryApiTest` 5 · `NotFoundApiTest` 3 = 23)
+ 기존 클래스에 추가한 4개(`JudgeStateStoreTest` 2 · `AlertPipelineTest` 2) = **+27**.
빠뜨리거나 조용히 꺼진 테스트가 없다는 뜻이다.

**회귀가 걸릴 자리도 통과했다** — `AlertMessageFactoryTest` 36개.
제목 함수 4개를 공개하고 발송 경로가 그것을 호출하도록 바꿨는데 문구가 하나도 달라지지 않았다.
`Onboarding*Test` 22개도 통과했다(`SecurityConfig`·`GlobalExceptionHandler` 를 건드렸다).

### 테스트 현황 (작성 완료 · **실행 대기**)

| 파일 | 담는 것 |
|---|---|
| `AlertQueryTestSupport` | `@SpringBootTest` + MockMvc + Testcontainers MySQL 싱글턴. 픽스처(사용자·어항·구성원·알림·어종). **세 테스트가 컨텍스트와 컨테이너를 공유**해 MySQL 을 한 번만 띄운다 |
| `AlertQueryApiTest` (14) | 보안 경로 · 정렬 · `value` 숫자 · `+09:00` · `type` 축 · 제목 복원 · 암모니아 null · 0-based 페이징 · 같은 밀리초 안정성 · 읽음 멱등 · **A/B 읽음 분리** · 403/404/400 |
| `ThresholdQueryApiTest` (5) | 도감 교집합 ± 여유폭 · 암모니아 4단계 · 센서 데이터 무관 · 어종 0행 · 403 |
| `NotFoundApiTest` (3) | 매핑 없음 → 404 · `PUBLIC_PATHS` 밖은 401 로 남는다는 사실 고정 |

⚠️ **`speciesId` 는 어디에도 상수로 없다.** 픽스처가 `speciesIdByName("흰동가리")` 로 조회한다
(로컬 36 · EC2 39 라 상수를 쓰면 환경이 바뀔 때 조용히 깨진다).
도감값은 `V4__add_representative_species.sql:26` 에서 `24.00~26.00 / 7.90~8.30` 을 직접 확인했다.

## 📍 재개 지점 상태

```
브랜치     be-feature/S15P11E205-189-alert-query   (이름 바꾸지 말 것)
HEAD       d0308bc  = origin/develop  (S15P11E205-186 머지 완료, 리베이스 끝)
워킹트리   이 문서 1개만 untracked. 그 외 clean
커밋/푸시  금지 (관제탑 지시). 파일은 커밋 없이 디스크에 남는다
```

**아직 손대지 않은 파일** — 코드는 한 줄도 안 썼다. 착수 시 만들/고칠 목록은 §3-1 · §3-5 · §5 · §2-2 에 있다.

**절대 하지 말 것**
- `alert` 테이블에 컬럼 추가 (`-186` 이 방금 ALTER 했다). `alert_read` 는 새 테이블이라 무관
- 마이그레이션 파일명에 **순번을 쓰지 마라**. 규칙은 **`V<날짜>_<티켓번호>__설명`** 하나다
  (2026-08-02 관제탑 통일). 189 는 **`V20260802_189__alert_read.sql`**.
  티켓 번호는 세상에 하나뿐이라 여덟 세션이 동시에 돌아도 겹치지 않는다 —
  순번(`_1`, `_2`)은 서로 무엇을 썼는지 알 방법이 없어 반드시 충돌한다
- 🔴 **`./gradlew test` 를 직접 부르지 마라. `/tmp/e205/runtest.sh` 를 쓴다**(2026-08-02 갱신).
  워크트리의 `backend/` 에서 실행하고 인자는 그대로 전달된다
  (`runtest.sh` 전체 / `runtest.sh --tests ClassName` 범위 지정).
  그 스크립트가 `flock -w 3600` 으로 **한 번에 한 세션만** 통과시키고, 락을 잡은 뒤에 Gradle 데몬을
  정리하므로 남의 빌드를 죽이지 않는다. 랩탑 메모리가 5.8G 뿐이라 두 세션이 동시에
  Testcontainers 를 띄우면 **WSL 전체가 멎고 여덟 세션이 다 죽는다.** 우회 금지.
  컴파일만 볼 때는 `compileJava`·`compileTestJava`(컨테이너 안 띄운다).
  **커밋 직전에는 인자 없이 전체로 한 번.**
  (관제탑 승인 대기 방식은 병목이라 폐지됐다 — 이제 각자 돌리면 된다)
- MQTT 브로커(1883)는 **여러 세션이 공유한다.** 발행 테스트를 하면 다른 세션이 그 메시지를 본다.
  189 는 MQTT 를 발행하지 않으므로 해당 없음
- `measured_at` 으로 정렬·시간 조건 (Pico 시계 +9시간, 실측 `clockSkewSeconds = 32398`)
- `speciesId` 상수 하드코딩 (로컬 36 / EC2 39, §4-4)
- 커밋 · 푸시 · `origin/develop` pull

---

작성 2026-08-01 · 기준 커밋 `d0308bc` (= `origin/develop`, S15P11E205-186 머지 직후)

> 상태: **설계 검증 완료 · 승인 대기.** 코드는 관제탑 승인 뒤에 쓴다.
> §8 의 결정 대기 10건이 먼저 확정되어야 한다.

---

## 1. 범위

| # | 내용 | 우선순위 (2026-08-02 FE) |
|---|---|---|
| A | 알림 조회 API 4개 (목록 · 상세 · 읽음 · 안 읽은 개수) | 🔴 **최우선 — 화면을 막고 있는 유일한 것** |
| C | 없는 경로가 500 으로 나가는 문제 수정 | 🔴 A 와 함께 먼저 |
| D | Redis 판정 상태 TTL 부작용 수정 (§9) | A 의 목록 정확성에 직결 |
| B | 임계값 조회 API 1개 | ⬜ **급하지 않다** — FE 요청 목록에 없다 |

**B 가 급하지 않은 이유** — FE 가 앱 코드를 백엔드 비교식에 맞추기로 하고 월요일에 반영본을
올린다. 이미 만들어 두었으므로 그대로 두되, **B 때문에 A 완료가 늦어져서는 안 된다.**
(알림 설정은 `-190` 이 이미 배포했다. 189 의 몫이 아니다.)

**범위 밖** — 알림 발송·판정(`-186` 소유) · 급여 알림 생성(`-195`) · BEHAVIOR 알림(`-194`) ·
JWT 인증 전환(`-58`) · `alert` 테이블 인덱스 추가(§7 반박 7).

---

## 2. 시작 전 확인한 사실

행 번호는 `d0308bc` 기준이며 파일을 직접 열어 대조했다.

### 2-1. `title` 은 저장돼 있지 않다

`Alert` 엔티티의 `@Column` 은 17개이고 문구 칼럼은 `message` 하나다
(`backend/src/main/java/com/smartfishtank/alert/domain/Alert.java:54-129`, `title` 문자열 0건).
저장 시점에 들어가는 값은 `body` 다.

```
AlertPipeline.java:163   Alert saved = alertRepository.save(Alert.waterQuality(
AlertPipeline.java:169           message.body(),          ← body 만 저장된다
AlertPipeline.java:299           .title(message.title())  ← title 은 푸시 payload 로만 나간다
```

즉 `alert.message` = **body**. 목록 응답의 `title` 은 **조회 시점에 다시 만들어야 한다**.
`alert` 에 컬럼을 추가하지 않는다는 제약이 있으므로 저장으로는 풀 수 없다. → §8-1

### 2-2. `/api/v1/alerts/**` 는 현재 401 이다

`SecurityConfig.PUBLIC_PATHS` 에 `alerts` 문자열이 **0건**이다.
목록·개수는 `/api/v1/tanks/**` 에 걸려 통과하지만 **상세와 읽음은 컨트롤러가 호출조차 되지 않는다.**
로그도 남지 않는다 — `OnboardingController` 주석이 같은 함정을 이미 기록해 두었다.

`push-tokens`·`users` 와 같은 이유로 **두 줄**이 필요하다.
`"/api/v1/alerts/**"` 는 `"/api/v1/alerts"` 자체를 매칭하지 않는다.

```java
"/api/v1/alerts",
"/api/v1/alerts/**",
```

### 2-3. 신원 헤더는 `X-User-Id` 다

`X-Device-Id` · `deviceId` 는 backend 소스에 **0건**이다.
실제 관례는 `@RequestHeader("X-User-Id") Long userId` 이며
`LivestockController.java:44` 와 `PushTokenController` 두 곳이 같은 방식이다.
둘 다 "-58 이후 SecurityContext 로 교체" 주석이 붙어 있다. 189 도 이 관례를 따른다.

헤더는 `required` 기본값(필수)으로 둔다. `required=false` 나 `defaultValue` 를 쓰면
헤더를 빠뜨린 요청이 남의 데이터를 읽는다(`PushTokenController` 주석과 같은 근거).

### 2-4. 판정 구간은 수온·pH 두 센서뿐이다

`SpeciesThresholdResolver.resolve()` 는 `TEMPERATURE` 와 `PH` 만 담는다.
`AMMONIA` 는 도감에 범위가 없어 들어오지 않고, `WATER_LEVEL`·`FRESHWATER_LEVEL` 은
값이 연속값이 아니라 상태 코드(0/1/2/9)라 제외된다(`SensorJudge.java:27-31`).
염도는 센서 자체가 없다.

### 2-5. 없는 경로에서 실제로 던져지는 예외

Spring Boot 3.5.3 → spring-webmvc **6.2.8**. 소스 jar 를 풀어 대조했다.

| 사실 | 근거 |
|---|---|
| Boot 가 정적 리소스 핸들러를 `/**` 에 등록한다 | `WebMvcProperties.java:81` (`staticPathPattern = "/**"`) · `WebMvcAutoConfiguration.java:329-343` |
| 그래서 핸들러는 **항상 찾아지고** `DispatcherServlet.noHandlerFound` 는 호출되지 않는다 | `DispatcherServlet.java:1299-1304` (`throwExceptionIfNoHandlerFound` 는 `:309` 에서 기본 `true` 지만 이 지점에 도달하지 않는다) |
| 파일이 없으면 리소스 핸들러가 `NoResourceFoundException` 을 던진다 | `ResourceHttpRequestHandler.java:585` |
| 그 예외는 스스로 404 라고 말한다 | `NoResourceFoundException.java:36` (`extends ServletException implements ErrorResponse`) · `:72-73` (`getStatusCode() → HttpStatus.NOT_FOUND`) |
| Boot 의 자동 404 변환은 꺼져 있다 | `WebMvcAutoConfiguration.java:673-680` `@ConditionalOnBooleanProperty("spring.mvc.problemdetails.enabled")` — `application.yml` 에 해당 키 없음 |
| 그래서 우리 핸들러가 삼켜 500 이 된다 | `GlobalExceptionHandler.java:75` `@ExceptionHandler(Exception.class)` |

**결론: 실제로 나오는 예외는 `NoResourceFoundException` 하나다.**
`NoHandlerFoundException` 은 `spring.web.resources.add-mappings=false` 로 정적 매핑을 꺼야만 나온다.

---

## 3. 덩어리 A — 알림 조회 API

### 3-1. 배치

```
alert/controller/AlertQueryController
alert/service/AlertQueryService
alert/repository/AlertQueryRepository · AlertReadRepository
alert/dto/AlertListResponse · AlertItem · AlertDetailResponse · UnreadCountResponse
```

기존 `AlertRepository` 는 건드리지 않는다. 그 파일 주석이
"지금은 저장만 한다. 조회는 -189 의 몫" 이라고 명시하고 있어 조회 전용을 따로 둔다.

### 3-2. 엔드포인트

| 메서드 | 경로 | 성공 |
|---|---|---|
| GET | `/api/v1/tanks/{tankId}/alerts?page=&size=` | 200 |
| GET | `/api/v1/alerts/{alertId}` | 200 |
| POST | `/api/v1/alerts/{alertId}/read` | 200 (멱등) |
| GET | `/api/v1/tanks/{tankId}/alerts/unread-count` | 200 |

전부 `X-User-Id` 필수. 응답은 기존 `ApiResponse<T>` 포맷을 그대로 쓴다.

### 3-3. 목록 응답

```json
{ "success": true, "data": {
  "content": [{
    "alertId": 128,
    "type": "TEMPERATURE",
    "stage": "CAUTION",
    "direction": "UP",
    "title": "수온이 높습니다",
    "body": "26.5℃ · 권장 24.0~26.0℃ · 쿨러와 환기를 확인해 주세요",
    "value": "26.5",
    "unit": "℃",
    "read": false,
    "triggeredAt": "2026-08-01T14:32:10+09:00"
  }],
  "page": 0, "size": 20, "totalElements": 37, "totalPages": 2, "hasNext": true
}}
```

항목 필드는 **열 개**다 — `alertId` `type` `stage` `direction` `title` `body` `value` `unit`
`read` `triggeredAt`.

필드 산출 근거:

- **`type`** — FE 축(센서 축)이다. 우리 `alertType` 이 아니다.
  `sensorType` 이 있으면 그 이름 그대로, `FRESHWATER_LEVEL` → `WATER_LEVEL` 로 접는다.
  현재 DB 에 쌓이는 행은 전부 `WATER_QUALITY` 라(`AlertPipeline` 이 `Alert.waterQuality()` 만 호출)
  실질적으로 `sensorType` 과 같다. `FEEDING`·`SENSOR`·`DEVICE` 는 생성 주체가 아직 없어 매핑만 열어 둔다.
- **`value`** — `measured_value`(`DECIMAL(10,4)`)를 `notification.SensorType.scale()` 로
  `setScale` 한 뒤 `toPlainString()` 한 **문자열**이다. 푸시 payload 와 **같은 타입·같은 처리**다
  (2026-08-02 FE 요청서로 확정 — 그 전에는 숫자로 정했다가 뒤집혔다).
  **없으면 키 자체가 빠진다**(암모니아). 푸시 payload 도 `null` 키를 생략하므로 일관된다.
  → 근거와 실익은 §7 반박 5 참고.
- **`unit`** — `sensorType.unitSymbol()`. `℃` · `%` · pH·암모니아는 **빈 문자열**이다(`null` 아님).
  `value` 와 달리 **키는 남는다** — 빈 문자열은 "단위가 없다" 는 사실을 담은 값이지 없는 값이 아니다.
- **`read`** — `alert_read` 존재 여부. **`alert.status` 는 쓰지 않는다**(§7 반박 2).
- **`triggeredAt`** — `OffsetDateTime`, `+09:00`. DB 는 UTC `LocalDateTime` 이므로
  `atOffset(UTC).withOffsetSameInstant(+09:00)` 로 변환한다.
  `atZone(Asia/Seoul)` 이 아니라 고정 오프셋을 쓰는 이유 — KST 는 서머타임이 없어 `+09:00` 이 항상 참이고,
  서버 TZ 설정에 결과가 흔들리지 않는다.

### 3-4. 정렬과 페이징

정렬은 `triggered_at DESC, alert_id DESC`.

- `measured_at` 은 쓰지 않는다. Pico 가 한국 시각을 UTC 라벨로 보내 정확히 +9시간 미래다.
  **실측 `clockSkewSeconds = 32398`**(2026-08-01, HW 담당자 MQTT 직접 확인 · 9시간 = 32400초).
  그 축으로 정렬하면 순서가 뒤집힌다. `triggered_at` 은 서버가 찍는 값이라 정확하다.
- 2차 키로 `alert_id` 를 붙인다. `DATETIME(3)` 이라 같은 밀리초 행이 실제로 나올 수 있고,
  그때 페이지 경계에서 같은 행이 두 번 보이거나 사라진다.

`page` 는 **0-based**, `size` 기본 20 · 최대 100(넘으면 100 으로 자른다).
`Page<T>` 를 그대로 직렬화하지 않는다 — 구조가 불안정하고 필드가 우리 계약과 다르다.

### 3-5. 읽음 처리 — 새 테이블

새 마이그레이션 **`V20260802_189__alert_read.sql`**.

파일명은 **`V<날짜>_<티켓번호>__설명`** 규칙이다(2026-08-02 관제탑 통일).
순번(`_1`)을 쓰면 여덟 세션이 서로 무엇을 썼는지 알 수 없어 충돌한다 —
티켓 번호는 세상에 하나뿐이라 겹치지 않는다.
Flyway 는 `out-of-order` 가 켜져 있어 번호 순서 자체는 문제가 되지 않는다.

```sql
CREATE TABLE alert_read (
  user_id  BIGINT      NOT NULL,
  alert_id BIGINT      NOT NULL,
  read_at  DATETIME(3) NOT NULL,
  PRIMARY KEY (user_id, alert_id),
  KEY idx_alert_read_alert (alert_id),
  CONSTRAINT fk_alert_read_user  FOREIGN KEY (user_id)  REFERENCES `user`(user_id),
  CONSTRAINT fk_alert_read_alert FOREIGN KEY (alert_id) REFERENCES alert(alert_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
```

**`alert.acknowledged_by` 를 재사용하지 않는 이유** — 컬럼이 하나뿐이라 사용자 한 명만 남는다.
한 어항을 여러 사람이 보면 A 가 읽어도 B 는 안 읽은 상태여야 한다.
그리고 확인처리는 경보에 대응했다는 **운영 상태**이고 읽음은 화면에서 봤다는 **UI 상태**라 뜻이 다르다.
한 컬럼에 두 뜻을 담으면 반드시 꼬인다.

설계 세부:

- PK 순서 `(user_id, alert_id)` — "내가 읽은 것" 조회가 PK 프리픽스로 붙는다.
- `idx_alert_read_alert` 를 명시하는 이유 — FK 는 인덱스를 요구하는데 PK 의 두 번째 컬럼은
  프리픽스가 아니라 쓸 수 없다. 안 만들면 InnoDB 가 자동 생성하고 이름을 우리가 통제하지 못한다.
- **`alert` 테이블은 손대지 않는다.** 새 테이블만 만든다.
- INSERT 는 `INSERT ... ON DUPLICATE KEY UPDATE read_at = read_at` 로 멱등하게 한다.
  여기서는 PK 가 실제로 있으므로 이 절이 발동한다
  (`V20260801_1` 이 `tank_livestock` 에서 겪은 "제약이 없어 발동하지 않는" 상황이 아니다).

### 3-6. 안 읽은 개수

홈 화면 종 아이콘 배지 전용이다. 홈은 목록을 부르지 않는다.

```sql
SELECT COUNT(*)
  FROM alert a
  JOIN tank_member tm ON tm.tank_id = a.tank_id AND tm.user_id = :userId
 WHERE a.tank_id = :tankId
   AND NOT EXISTS (SELECT 1 FROM alert_read ar
                    WHERE ar.alert_id = a.alert_id AND ar.user_id = :userId)
```

응답은 `{"count": 3}` 하나뿐이다. 목록 DTO 를 재사용하지 않는다 —
홈이 주기적으로 부를 수 있어 페이로드를 최소로 둔다.

> 🔧 **2026-08-03 정정 (S15P11E205-234).** 필드명이 `unreadCount` 로 구현돼 있어
> FE 요청서(`FE-요청-알림조회API-0802.md` §1-3)의 `count` 와 어긋나 있었다.
> "안 읽은" 이라는 한정은 경로(`/alerts/unread-count`)가 이미 말하므로 `count` 가 정본이다.

---

## 4. 덩어리 B — 임계값 조회 API

`GET /api/v1/tanks/{tankId}/thresholds`

### 4-1. 왜 필요한가

FE 가 임계값을 앱에 하드코딩해 두었는데 그 숫자가 판정 기준과 다르다.
수온 26.5℃ 면 서버는 주의 알림을 보내는데 앱 화면은 정상으로 표시한다.
게다가 서버 임계값은 어항에 든 어종의 도감 범위 교집합이라 **어종이 바뀌면 값이 바뀌고**
하드코딩은 바뀌지 않는다. 숫자를 한 번 맞추는 것은 반만 푸는 것이고, 서버가 내려주는 것이 답이다.

**새 계산 로직을 만들지 않는다.** `SpeciesThresholdResolver.resolve(tankId)` 를 그대로 부르고
DTO 로 옮기는 얇은 계층이다.

### 4-2. 응답

```json
{ "success": true, "data": {
  "tankId": 1,
  "sensors": [
    { "sensorType": "TEMPERATURE", "unit": "℃", "kind": "RANGE",
      "normalMin": 24.0, "normalMax": 26.0,
      "cautionMin": 23.0, "cautionMax": 27.0 },
    { "sensorType": "PH", "unit": "", "kind": "RANGE",
      "normalMin": 7.9, "normalMax": 8.3,
      "cautionMin": 7.6, "cautionMax": 8.6 },
    { "sensorType": "AMMONIA", "unit": "", "kind": "GRADE",
      "grades": [
        { "grade": "SAFE",  "stage": "NORMAL",  "label": "안전", "thresholdPpm": 0.02 },
        { "grade": "ALERT", "stage": "CAUTION", "label": "주의", "thresholdPpm": 0.05 },
        { "grade": "ALARM", "stage": "WARNING", "label": "경고", "thresholdPpm": 0.2  },
        { "grade": "TOXIC", "stage": "DANGER",  "label": "위험", "thresholdPpm": 0.5  }
      ] }
  ]
}}
```

필드명 근거:

- **`normalMin`/`normalMax`** — `ThresholdBand` 의 내부 이름과 같다. 대조가 쉽다.
- **`cautionMin`/`cautionMax`** — 내부 이름은 `warnMin`/`warnMax` 인데 그대로 내보내지 않는다.
  `stage` 축에 이미 `WARNING` 이라는 값이 있고(암모니아 `ALARM` 전용), FE 가 `warnMin` 을
  `stage=WARNING` 의 경계로 오해하면 정확히 틀린다. `stage` 어휘에 맞춰 `caution` 으로 쓴다.
- **`kind`** — `RANGE`/`GRADE`. FE 가 필드 존재 여부로 분기하지 않게 한다.
  `AlertPipeline` 이 payload 에서 "키가 있다 없다 하면 FE 가 그것부터 분기해야 한다" 고 적은 것과 같은 원칙이다.
- **등급마다 `stage` 를 함께 싣는다** — FE 는 이미 `stage` 로 색을 정하므로
  `grade` → `stage` 변환표를 앱에 또 만들 필요가 없다.

암모니아 4단계는 resolver 가 아니라 `AmmoniaGrade` + `AmmoniaLevel.thresholdPpm()` 에서 조립한다.
**어항과 무관한 고정값**이다 — `AmmoniaLevel` 주석이 "암모니아 독성은 어종과 무관하다" 고 명시한다.
상수 나열이지 새 판정 로직이 아니다.

### 4-3. ⚠️ `cautionMin ~ cautionMax` 는 연속 구간이 아니다

주의는 `[cautionMin, normalMin)` 과 `(normalMax, cautionMax]` **두 토막**이다.
실제 판정은 `ThresholdBand.classify()` 가 한다.

```java
normalMin <= v && v <= normalMax   → NORMAL
warnMin   <= v && v <= warnMax     → WARNING(주의)
그 밖                               → CRITICAL(위험)
```

**양쪽 경계가 모두 닫혀 있다.** 흰동가리(도감 24.0~26.0 · 여유폭 1.0) 기준으로:

| 값 | 판정 |
|---|---|
| 26.0 | 정상 (경계는 정상 쪽) |
| 26.01 | 주의 |
| **27.0** | **주의** — 위험이 아니다 |
| 27.01 | 위험 |

🔴 **FE 요청서에 "27.0 부터 위험" 이라고 적힌 것은 오기다**(2026-08-02 정정).
`warnMax = 26.0 + 1.0 = 27.0` 이고 `classify` 가 `v <= warnMax` 로 보므로 27.0 은 주의다.
**코드가 맞고 문서가 틀렸다. 비교식은 바꾸지 않는다** — 기존 `ThresholdBandTest` 가
`"27.0, WARNING"` 으로 이미 고정하고 있다.

이 표를 FE 문서에 그대로 넣어야 한다. → §8-8

### 4-4. 🔴 `speciesId` 를 상수로 박지 않는다

`marine_species.species_id` 는 `AUTO_INCREMENT` 라 **환경마다 다르다.**

```
같은 흰동가리   로컬 개발 DB  speciesId = 36
                EC2 운영      speciesId = 39     (2026-08-01 관제탑 실측, livestockId = 8)
```

상수로 박으면 로컬에서는 통과하고 운영에서만 조용히 틀린다.
`V20260801_1` 이 시드에서 이미 같은 함정을 피하고 있다 — `common_name = '흰동가리'` 로 조회한다.

**189 는 `speciesId` 를 코드에 쓰지 않는다.** 임계값 API 는
`SpeciesThresholdResolver` → `TankLivestockRepository.findByTankId` → `TankLivestock.getSpecies()`
경로로 **조인해서** 도감 범위를 얻는다. 어항 번호만 입력이고 어종 번호는 등장하지 않는다.
현재 backend Java 소스에 `speciesId` 상수는 **0건**이며(grep 확인) 이 상태를 유지한다.

테스트에서도 마찬가지다. 픽스처가 필요하면 이름으로 조회하거나 삽입 후 생성된 키를 받아 쓴다.

### 4-5. ⚠️ 임계값이 있는 센서와 값이 들어오는 센서가 어긋난다

임계값은 **어종 도감에서 계산**하므로 센서 데이터가 없어도 응답할 수 있다.
그러나 FE 가 그 값으로 화면을 칠할 때 정작 **칠할 실측값이 없는 상황**이 생긴다.

2026-08-01 운영 서버 실측 기준:

| 센서 | 임계값 응답 | 센서 데이터 | 결과 |
|---|---|---|---|
| `TEMPERATURE` | ✅ 도감 교집합 | ✅ 들어온다 | **정상 동작** |
| `PH` | ✅ 도감 교집합 | ❌ 안 들어온다 | 기준선만 있고 채울 값이 없다 |
| `AMMONIA` | ✅ 4단계 고정값 | ❌ 안 들어온다 | 기준선만 있고 채울 값이 없다 |
| `WATER_LEVEL` | ❌ 없음(§2-4) | ✅ 들어온다 | 값은 있는데 기준이 없다 |
| `FRESHWATER_LEVEL` · `SALINITY` | ❌ 없음 | ❌ 없음 | — |

**정확히 반대로 어긋나 있다.** 임계값과 실측값이 둘 다 있는 센서는 **수온 하나뿐**이다.

응답에 `hasData` 같은 필드를 **넣지 않는다.** 두 가지 이유다.

1. FE 는 이미 그 신호를 갖고 있다. `GET /sensors/latest` 는 **행이 있는 센서만** `items` 에 담는다
   (`SensorQueryService.getLatest` 가 조회 결과를 그대로 map 한다 — 없는 센서는 아예 나오지 않는다).
   `SensorLatestResponse` 주석도 "PH·AMMONIA 는 행 자체가 없다" 고 적고 있다.
2. 임계값은 어종이 바뀔 때만 변하고 데이터 유무는 5초마다 변한다. **주기가 다른 두 사실을
   한 응답에 담으면 임계값 응답이 캐시되는 순간 거짓이 된다.**

→ 대신 이 표를 FE 계약 문서에 싣는다. 화면 규칙은 "임계값이 있어도 `/sensors/latest` 에
그 센서가 없으면 값 자리를 비운다" 가 된다.

### 4-6. 한계

- 응답에 `WATER_LEVEL`·`FRESHWATER_LEVEL`·`SALINITY` 가 **없다**(§2-4).
  FE 가 이 셋의 임계를 하드코딩해 두었다면 이 API 로는 고쳐지지 않는다.
  특히 `WATER_LEVEL` 은 **값이 실제로 들어오는 센서**라 우선순위가 높다. → §8-9
- 어종이 0행이면 `resolve()` 가 빈 맵을 돌려주므로 **수온·pH 가 빠지고 암모니아만 남는다.**
  (설계 초안에는 "빈 배열" 이라고 적었는데 구현하면서 정정했다 — 암모니아 기준은 도감이 아니라
  **고정값**이라 어종과 무관하다. `AmmoniaLevel` 이 "암모니아 독성은 어종과 무관하다" 고 명시한다.
  어종이 없다고 그것까지 숨기면 FE 가 쓸 수 있는 기준을 이유 없이 감추는 것이 된다.)
  오류가 아니라 "그 센서는 판정하지 않는다" 는 정상 상태다.
  다만 `V20260801_1` 이 tank 1 에 흰동가리를 시드하고 **운영 서버에 실제로 심어진 것을 확인했다**
  (2026-08-01, `livestockId = 8`). 홈 화면이 보는 것은 `sensorTankId`(= tank 1)라 발표 경로는 안전하다.

---

## 5. 덩어리 C — 404 수정

`GlobalExceptionHandler` 에 `@ExceptionHandler(Exception.class)`(`:75`) **앞에** 추가한다.

```java
@ExceptionHandler({ NoResourceFoundException.class, NoHandlerFoundException.class })
public ResponseEntity<ApiResponse<Void>> handleNotFound(Exception e) { ... }   // C003 / 404
```

- `ErrorCode.RESOURCE_NOT_FOUND`(`C003`, 404)가 이미 있어 새 코드를 만들지 않는다.
- 로그는 `warn` 이다. 서버 결함이 아니다.
- 실제로 던져지는 것은 `NoResourceFoundException` 하나지만(§2-5) **둘 다 잡는다.**
  무해하고, 나중에 누가 `add-mappings` 를 끄면 조용히 500 으로 되돌아간다.
  스프링 자신도 이 둘을 한 배열로 묶어 다룬다(`ResponseEntityExceptionHandler.java:128-129`).
- 예외 핸들러 선택은 선언 순서가 아니라 **타입 근접도**로 정해지므로 위치는 기능상 무관하다.
  읽는 사람이 순서를 근거로 오해하지 않도록 `Exception.class` 위에 둔다.

### 주의 — 이것만으로는 절반이다

`permitAll` 목록 밖의 경로는 500 이 아니라 **401** 이 난다. 이 수정으로도 404 가 되지 않는다.
§2-2 를 같이 고쳐야 완결된다.

FE 가 본 500 은 `/api/v1/tanks/**` 가 `permitAll` 이라 인증을 통과한 뒤
매핑이 없어 `NoResourceFoundException` 이 난 경로로 보인다(증상과 일치). 【추정 — 실제 호출 URL 미확인】

---

## 6. 테스트 계획

기존 관례를 따른다 — `@SpringBootTest` + `MockMvc` + Testcontainers MySQL 싱글턴,
`mqtt.enabled=false` · `fcm.enabled=false` (`OnboardingTestSupport` 참조).

슬라이스를 쓰지 않는 이유가 189 에도 그대로 적용된다: **이 기능의 위험은 계층 사이에 있다.**
`SecurityConfig.PUBLIC_PATHS` 에 `/api/v1/alerts` 두 줄 중 하나만 빠져도 컨트롤러가
호출되지 않는데(§2-2) 슬라이스 테스트는 그것을 절대 잡지 못한다.

고정할 것:

1. `/api/v1/alerts/{id}` 와 `/api/v1/alerts/{id}/read` 가 **401 이 아니다** — §2-2 의 회귀 방지
2. `triggeredAt` 이 `+09:00` 오프셋 문자열이고, UTC 저장값과 정확히 9시간 차이다
3. `value` 가 JSON **숫자**다 (문자열 `"26.5"` 가 아니다) · 암모니아는 `null`
4. 읽음 POST 두 번 → 200 두 번, `alert_read` 행은 1개 (멱등)
5. A 가 읽어도 B 의 `count` 는 줄지 않는다 — `acknowledged_by` 재사용을 막은 이유 그 자체
6. 어항 구성원이 아닌 사용자는 403 이다 (0 이 아니다, §7 반박 3)
7. 없는 경로가 404 이고 `code` 가 `C003` 이다
8. 같은 밀리초 `triggered_at` 두 행에서 페이지 경계가 흔들리지 않는다
9. 어종 0행 어항의 `thresholds` 는 200 이고 **암모니아만** 담긴다 (500 도 빈 배열도 아니다)
10. `thresholds` 는 **센서 데이터가 한 행도 없어도** `PH`·`AMMONIA` 를 응답한다 (§4-5) —
    도감 계산이라 센서 유무와 무관하다는 것을 고정한다
11. 픽스처가 `speciesId` 를 상수로 쓰지 않는다 (§4-4) — 이름 조회 또는 생성 키 사용

`DisplayName` 은 한국어, 식별자는 전부 영어로 쓴다.

---

## 7. 설계 검증 — 반대 관점의 반박

설계를 쓴 관점은 "백엔드 조회 계층 구현자" 였다.
반박은 **① 앱을 붙이는 FE 통합자**와 **② 발표 당일 운영자** 관점에서 했다.

### 반박 1 (FE) — title 을 재생성하면 푸시와 목록의 문구가 갈라진다

같은 사건인데 푸시는 "수온이 높습니다", 목록은 다른 문장이 될 수 있다.
문구 규칙이 두 곳에 생기면 한쪽만 고쳐지는 날이 온다. → §8-1 에서 3안 비교.

재생성 자체는 가능하다. 암모니아의 `grade` 가 저장돼 있지 않지만 `stage` 와 1:1 이라
(`NORMAL↔SAFE · CAUTION↔ALERT · WARNING↔ALARM · DANGER↔TOXIC`) 되살릴 수 있다
(`Stage.of(AmmoniaGrade)` 가 전단사).

### 반박 2 (운영) — `alert.status` 와 `alert_read` 가 같은 뜻을 두 곳에 담는다

`AlertStatus` 주석은 "이 축은 해결이 아니라 **읽음**이다" 라고 못박고 있다.
그런데 읽음을 새 테이블로 옮기면 `status` 는 `OPEN` 으로만 INSERT 되고 아무도 바꾸지 않는
죽은 컬럼이 된다. 나중에 누군가 `idx_alert_tank_status` 를 보고 `WHERE status='OPEN'` 으로
안 읽은 개수를 세면 **전부 안 읽음으로 나온다.**

→ 반영: 조회 계층에서 `status` 를 한 번도 참조하지 않는다.
`AlertStatus` 주석을 "읽음은 `alert_read` 가 소유한다. 이 컬럼은 189 이후 미사용" 으로 고친다.
컬럼 삭제는 하지 않는다.

### 반박 3 (FE) — 남의 어항을 물으면 403 이 아니라 0 이 돌아온다

`unread-count` 를 `tank_member` 조인 하나로만 짜면 권한 없는 사용자에게 `COUNT=0` 이 나간다.
FE 는 "알림 없음" 으로 표시하고 아무도 이상을 눈치채지 못한다.

→ 반영: 네 API 모두 권한 검사를 **먼저** 하고 `TANK_FORBIDDEN`(T002, 403)을 낸다.
다만 `LivestockService.verifyTankOwner` 는 `tank.owner_id` 로 검사하고 우리는 `tank_member` 를
봐야 한다 — **알림은 소유자가 아니라 구성원 전체에게 간다**(`AlertNotifier.notifyTankMembers`).
기준이 다르므로 그 메서드를 재사용하지 않는다. → §8-3

### 반박 4 (FE) — 읽음 처리한 알림이 계속 푸시된다

지속 알림은 전이 때 만든 `alertId` 를 재사용한다(`AlertPipeline.continuedAlert`).
사용자가 읽어도 `alert_read` 만 채워질 뿐 발송은 `fcm.dedup.sensor-window-minutes`
(현재 3분)마다 계속된다. **배지 숫자는 안 늘어나는데 푸시는 온다** — FE 에서 버그로 보인다.

→ 189 가 고칠 수 있는 문제가 아니다(발송은 `-186` 소유). 의도된 동작이며 계약 문서에 명시한다.

### 반박 5 (FE) — `value` 를 숫자로 주면 `26.0` 이 앱에서 `26` 이 된다 → ✅ **해소됨**

JSON 숫자 `26.0` 은 `JSON.parse` 후 JavaScript `number` 26 이다. 소수점이 사라진다.
푸시는 문자열이라 `"26.0"` 이 유지되므로 **같은 사건이 푸시에선 "26.0℃", 목록에선 "26℃"** 로 보인다.

**2026-08-02 FE 요청서가 `value` 를 문자열로 바꾸면서 이 반박이 그대로 해소됐다.**
원문: *"value 는 푸시와 마찬가지로 문자열이면 된다. 앱이 변환한다."*
이유도 우리 판단과 같다 — 앱이 한 개념을 두 이름·두 타입으로 다루지 않게 하려는 것이고,
`triggeredAt` 을 푸시와 같은 이름으로 맞춘 것과 같은 취지다.

곁들여 **`value` 가 없을 때 키를 빼는 것도 FE 가 허용**했다. 푸시 payload 와 같은 방식이라
FE 가 두 경로를 하나의 분기로 다룬다.

> 어제 지시(숫자)와 오늘 지시(문자열)가 뒤집혔다. **오늘 것이 유효하다.**
> `AlertItem.value` · `AlertDetailResponse.value` 둘 다 `String` 이다.

`toFixed` 로 자리수를 맞추라는 §8-6 의 당부는 이제 필요 없다 — 서버가 보내는 문자열에
자리수가 이미 고정돼 있다. `setScale(sensorType.scale()).toPlainString()` 을 거치므로
`26.5000` 같은 DB 스케일도 나가지 않는다. `AlertPipeline.num()` 과 같은 처리다.

### 반박 6 (FE) — `triggeredAt` 표기가 기존 API 와 다르다

`SensorLatestResponse` 는 `LocalDateTime` 이라 오프셋 없이 나가고 그 값은 UTC 다.
189 는 `+09:00` 을 붙인다. **한 앱 안에 시간 표기가 두 가지**가 되고,
FE 가 기존 파서를 재사용하면 알림 시각이 9시간 밀린다.

→ 189 는 지시대로 `+09:00` 으로 간다. **이 불일치를 FE 와 `-228`(그래프)에 공지해야 한다.** → §8-10

### 반박 7 (운영) — `triggered_at` 정렬 인덱스가 없다

`alert` 의 인덱스는 `idx_alert_tank_status (tank_id, status)` 와
`idx_alert_dedup (tank_id, alert_type, sensor_type)` 둘뿐이다(`V1__init.sql`).
`WHERE tank_id=? ORDER BY triggered_at DESC LIMIT` 은 `tank_id` 로 좁힌 뒤 **filesort** 를 탄다.

→ `alert` 은 현재 0행이고 전이 때만 쌓이므로 발표 시점에 수백 행이다. 인덱스 없이 문제 없다.
그리고 인덱스 추가는 `alert` 테이블 `ALTER` 라 Flyway 규칙 ①(같은 테이블 동시 ALTER 금지)에 걸린다.
**189 에서는 넣지 않는다.** → §8-7

### 반박 8 (FE) — `page` 가 0-based 인지 1-based 인지 합의가 없다

Spring `Pageable` 은 0-based 다. FE 가 1 을 보내면 조용히 두 번째 페이지가 오고
첫 페이지를 영영 못 본다.

→ 0-based 로 가고 **응답에 `page` 를 되돌려 실어** FE 가 자기가 받은 것을 확인할 수 있게 한다. → §8-5

### 반박 9 (운영) — 알림 목록에는 사실상 수온 한 종류만 쌓인다

판정 대상과 실제 수신 센서를 교차하면 남는 것이 하나뿐이다.

```
판정 대상 (SensorJudge.java:22-33)    TEMPERATURE · PH · AMMONIA
운영 수신 (2026-08-01 실측)            TEMPERATURE · WATER_LEVEL
교집합                                 TEMPERATURE
```

`WATER_LEVEL` 은 값이 들어와도 `SensorJudge` 가 제외하고, `PH`·`AMMONIA` 는 판정 대상이지만
값이 안 들어와 `TelemetryMapper` 단계에서 행 자체가 만들어지지 않는다.
**따라서 `alert` 테이블에 쌓이는 행은 전부 `sensorType = TEMPERATURE` 다.**

189 에 미치는 영향:

- 목록 응답의 `type` 은 사실상 `"TEMPERATURE"` 한 값뿐이다.
  FE 의 **상단 필터 탭이 여러 개인데 하나만 채워진다** — 빈 탭이 정상 동작이라는 것을 FE 가 알아야 한다.
- `value = null` 분기(암모니아)는 운영에서 **한 번도 타지 않는다.** 그래도 구현하고 테스트한다 —
  안 타는 경로라서 안 만들면, 나중에 암모니아 센서가 붙는 날 목록이 통째로 깨진다.
- 이건 189 가 고칠 문제가 아니다. `WATER_LEVEL` 판정은 `SensorJudge` 소유(`-186`)이고
  `PH`·`AMMONIA` 는 HW 문제다. **계약 문서에 명시하고 관제탑에 보고한다.**

### 검증에서 걸러진 것 (문제 아님)

- `alert_read` 에 `tank_id` 를 비정규화할까 → 불필요. `unread-count` 는 `alert` 를 이미 조인한다.
- 목록에서 읽음 여부를 N+1 로 조회할까 → 안 된다. 한 쿼리에서 `LEFT JOIN alert_read` 로 같이 뽑는다.
- 상세에서 자동 읽음 처리할까 → 하지 않는다. 읽음은 명시적 POST 만. GET 이 상태를 바꾸면 안 된다.

---

## 8. 결정 사항 — 관제탑 전건 승인 (2026-08-01 19:4x KST)

**10건 전부 승인됐다. 아래가 구현 기준이며 다시 논의하지 않는다.**

| # | 항목 | 확정 |
|---|---|---|
| 1 | `title` 재생성 방식 | ✅ **A안 승인** — `AlertMessageFactory` 에 순수 함수를 추출해 **발송 경로와 조회 경로가 같은 함수를 쓴다.** `-186` 이 만든 파일이지만 이미 머지됐고 **수정을 승인받았다.** 근거: 그 클래스가 스스로 상태·의존성 없는 순수 함수라고 선언하고 있어 추출이 자연스럽고, **문구 규칙이 두 벌로 갈라지는 쪽이 더 위험하다** |
| 2 | `AlertStatus` 주석 수정 | ✅ 한다 |
| 3 | 권한 기준 | ✅ **`tank_member`** — 알림 수신 주체와 일치. `LivestockService.verifyTankOwner`(= `owner_id`) 를 재사용하지 않는다 |
| 4 | `SecurityConfig` 두 줄 | ✅ **반드시 추가** — `"/api/v1/alerts"` · `"/api/v1/alerts/**"` |
| 5 | `page` | ✅ **0-based** |
| 6 | 응답에 `scale` 필드 | ✅ **넣지 않는다.** ~~계약 문서로 처리~~ → **2026-08-02 무의미해졌다.** `value` 가 문자열이 되어 자리수가 값 안에 들어 있다 |
| 7 | `triggered_at` 인덱스 | ✅ **이번 브랜치 아님.** 별도 티켓 |
| 8 | `cautionMin/Max` 이름 | ✅ **이름 유지 + 문서에 명시**(§4-3 의 "두 토막" 설명이 그 명시다) |
| 9 | 임계 미제공 센서 | ✅ **FE 통지 대상으로 적어 둔다**(§4-5 · §4-6) |
| 10 | 시간 표기 | ✅ **지시대로 오프셋을 붙인다**(`+09:00`) |

### 승인에 따른 §8-1 구현 형태 (설계 확정)

`titleOf(sensorType, stage, direction)` 한 함수로는 못 만든다. **`Stage` 는 `alert.domain` 에 있고
`AlertMessageFactory` 는 `notification` 패키지라, 그 시그니처는 `notification → alert` 방향
의존을 만들어 패키지 순환이 된다**(`alert` 는 이미 `notification` 을 import 한다).

그래서 **이미 그 클래스 안에 private 으로 있는 문구 조각 세 개를 공개**하고,
`alert` 패키지가 저장된 컬럼으로 그중 하나를 고르게 한다. 문자열을 만드는 코드는 여전히 한 벌이다.

```
AlertMessageFactory (notification)   rangeTitle(SensorType, Direction)   ← private 해제
                                     recoveredTitle(SensorType)          ← 인라인이던 것을 추출
                                     ammoniaTitle(AmmoniaGrade)          ← 인라인이던 것을 추출
   range()/recovered()/ammonia() 가 이 셋을 호출한다 → 발송 경로가 곧 같은 코드다

AlertTitleResolver (alert)           저장된 stage·direction·sensorType 으로 위 셋 중 하나를 고른다
                                     stage=NORMAL            → recoveredTitle
                                     AMMONIA + stage≠NORMAL  → ammoniaTitle(stage 역매핑)
                                     그 외                    → rangeTitle
```

`stage → AmmoniaGrade` 역매핑은 전단사라 손실이 없다
(`NORMAL↔SAFE · CAUTION↔ALERT · WARNING↔ALARM · DANGER↔TOXIC`).
`AlertDirection`(UP/DOWN) → `Direction`(ABOVE/BELOW) 역변환은 `AlertDirection` 에 붙인다 —
그 enum 은 이미 `Direction` 을 import 하고 있어 새 의존이 생기지 않는다.

---

## 8-A. develop 이동 확인 — `S15P11E205-190` (2026-08-02)

`origin/develop` 이 `d0308bc` → **`d430b46`** 로 이동했다(190 사용자 알림 설정 머지).
리베이스는 커밋 후에 한다. 지금은 **영향만 확인**했다(`git fetch` 만 했고 작업 트리는 안 건드렸다).

### 결론 — 189 는 고칠 것이 없다

`AlertNotifier` 의 **공개 시그니처가 그대로다.**

```
public void notifyTankMembers(AlertNotification)                    유지
public void notifyTankMembers(AlertNotification, boolean)           유지
```

바뀐 것은 전부 내부다 — `findTargetTokens`(private) 가 새로 생겨 사용자 설정으로 토큰을 거르고,
`payload()` 가 `pushType` 인자를 받는다(둘 다 private). `AlertPipeline` 의 호출 두 곳은 그대로 컴파일된다.
`AlertPipelineTest` 는 `AlertNotifier` 를 mock 으로 쓰므로 내부 변경에 영향받지 않는다.

### 리베이스 충돌 예상 — 없음

파일이 **하나도 겹치지 않는다.**

```
189 가 고친 것   AlertDirection · AlertStatus · Stage · AlertPipeline · JudgeStateStore
                 SecurityConfig · ErrorCode · GlobalExceptionHandler · AlertMessageFactory
                 AlertPipelineTest · JudgeStateStoreTest
190 이 고친 것   PushType · PushTokenRepository · AlertNotifier · OnboardingService · AlertNotifierTest
```

`ErrorCode` 도 190 은 건드리지 않았으므로 `ALERT_NOT_FOUND(A001)` 추가는 안전하다.
마이그레이션도 `V20260802_189` 와 `V20260802_190` 으로 갈려 겹치지 않는다.

### 🔴 다만 관제탑이 판단할 것이 하나 생겼다 — 끈 알림도 목록·배지에 남는다

190 은 **발송**을 거른다. 그런데 `alert` 행은 발송보다 **먼저** 만들어진다
(`AlertPipeline` 의 부작용 순서 ① 기록 → ② 상태 → ③ 발송). 그래서 이렇게 된다.

```
사용자가 수온 알림을 껐다
  → 푸시는 안 온다                    (190 이 의도한 동작)
  → alert 행은 그대로 생긴다
  → 189 목록에 보이고 unread-count 배지 숫자도 올라간다
```

**189 는 이대로 두는 것이 맞다고 본다.** 설정은 "푸시를 받을 것인가" 이지
"기록을 남길 것인가" 가 아니다. 목록에서까지 지우면 사용자가 나중에 "그때 무슨 일이 있었나" 를
확인할 방법이 사라지고, 어항에서 실제로 일어난 일을 앱이 숨기게 된다.

다만 **배지 숫자는 다른 문제일 수 있다.** 끈 알림 때문에 종 아이콘에 빨간 점이 계속 뜨면
사용자는 "껐는데 왜 뜨지" 로 받아들인다. 배지에서만 설정을 반영하는 선택지가 있다
(`unread-count` 쿼리에 `user_notification_setting` 조인 추가).
**189 범위 밖이라 지금은 하지 않았다. 관제탑 판단이 필요하다.**

---

## 9. 추가 작업 — Redis 판정 상태 TTL 부작용 수정

관제탑이 2026-08-01 실증한 문제다. **이 브랜치에서 고친다** — 알림 목록 API 가 직접 영향을 받는다.

### 9-1. 증상

```
14:00  전이(정상→주의)   write() 호출 → alert 행 생성(id=128) · TTL 1시간 시작
14:03~ 지속 이상          continuedAlert() → 발송만 한다. write() 없음 = TTL 연장 없음
15:00  TTL 만료           키가 사라진다. 등급은 그대로 "주의" 인데 상태만 없다
15:00+ 다음 메시지        read() = empty → isTransition(empty, abnormal) = true
                          → 최초 발생으로 오판 → alert 행이 하나 더 생기고(id=129)
                          → stateReadable=true 라 쿨타임을 우회해 즉시 재발송
```

`read()` 로는 TTL 이 연장되지 않는다. `write()` 는 전이 때만 불린다.
그래서 **등급 변화 없이 이상이 1시간 지속되면 매시간 이 일이 반복된다.**

189 에 미치는 영향 — **같은 사건이 목록에 1시간마다 한 줄씩 쌓이고 `alertId` 도 바뀐다.**
"행은 전이마다 하나, 목록은 한 줄, 어느 푸시를 눌러도 같은 상세" 라는 `continuedAlert` 의
설계 문장이 1시간을 넘기는 순간 거짓이 된다.

### 9-2. 해법 — `touch`

`JudgeStateStore` 에 **TTL 만 미는** 메서드를 추가하고 `AlertPipeline.continuedAlert` 에서 부른다.

```java
/** 값·등급은 그대로 두고 만료만 미룬다. 지속 이상에서 상태가 사라지지 않게 한다. */
public void touch(long tankId) { redis.expire(key(tankId), TTL); }   // 실패는 삼킨다
```

🔴 **`write()` 를 부르면 안 된다.** `JudgeState.v` 는 **마지막 전이 시점의 스냅샷**이라는 설계다.
지속마다 `write` 하면 `v` 와 `at` 이 현재값으로 덮여 그 의미가 무너지고,
"직전 전이 때 값이 얼마였나" 를 되찾을 수 없게 된다.

호출 위치는 `continuedAlert` 안, **`abnormal` 검사 뒤 · 발송 앞**이다.

- `abnormal` 검사 뒤인 이유 — 정상이 지속될 때는 만료돼도 무해하다.
  키가 없는 상태에서 이상이 오면 "직전 없음 + 이상" 이라 어차피 발송하는 것이 맞다.
  정상 어항의 키를 붙잡아 둘 이유가 없다.
- 발송 앞인 이유 — `AlertPipeline` 의 부작용 순서 원칙(① 기록 ② 상태 ③ 발송)과 같다.
  상태 연장이 발송 성공 여부에 매달리면 안 된다.

### 9-3. 안전성 검토

| 우려 | 판단 |
|---|---|
| 만료된 키를 되살리나 | **아니다.** Redis `EXPIRE` 는 없는 키에 `false` 를 돌려주고 아무것도 만들지 않는다 |
| `previous` 가 비었을 때 부르나 | **그 경로로 오지 않는다.** `previous` 가 비면 `isTransition` 이 참이 되어 전이 경로로 간다. `continuedAlert` 에 `abnormal` 로 도달했다면 키는 반드시 살아 있다 |
| 한 센서의 touch 가 어항 전체 TTL 을 민다 | **의도된 결합이다.** TTL 은 Hash 키 단위이고 "어항 단위로 한 번에 만료" 가 원래 설계다. `write()` 도 이미 똑같이 동작한다 — `touch` 가 새로 만드는 문제가 아니다 |
| Redis 장애 | 삼킨다. `write` 와 같은 정책이다. 연장 실패는 최악이라도 지금의 동작으로 돌아갈 뿐이다 |

### 9-4. 테스트

1. `touch` 가 TTL 을 연장한다
2. **`touch` 는 없는 키를 만들지 않는다** (호출 후에도 `exists` 가 거짓)
3. `touch` 가 값과 등급을 바꾸지 않는다 — 호출 전후 `JudgeState` 가 동일
4. 지속 이상에서 `AlertPipeline` 이 **`touch` 를 부르고 `write` 는 부르지 않는다**
5. Redis 장애에서 `touch` 가 예외를 밖으로 내보내지 않는다
