# S15P11E205-229 어항 설정 API — 설계서 · 설계 검증 보고

> **세 줄 요약** (작업을 멈출 때마다 갱신한다. 새 세션은 여기서 출발한다.)
>
> - **한 것**: 사전 조사 → 설계 → 설계 검증(반박) 12건 → 구현. **`origin/develop` = `9befd0f` 로 리베이스 완료(§9).** 자기호출 트랜잭션 결함(§6.2)과 **권한 기준 결함(§9.2 — 소유자 기준이면 실사용자 전원 403)** 두 건을 찾아 고쳤다. `gradlew compileTestJava` **BUILD SUCCESSFUL**.
> - **다음 할 것**: **관제탑이 `/tmp/e205/runtest.sh` 를 패치하기를 기다린다(§8).** 패치되면 ① `runtest.sh --tests '*TankSettingApiTest'` → ② 통과 시 인자 없이 전체 1회 → ③ 커밋 허가 요청. **테스트는 아직 한 번도 돈 적이 없다** — 컴파일만 통과한 상태다.
> - **막힌 것**: **공유 스크립트 `/tmp/e205/runtest.sh` 결함(§8).** `pkill -f GradleDaemon` 이 자기 부모 bash 를 죽여 Gradle 이 실행되지 않는다(재현 확인). 파일 mtime 11:14 그대로라 아직 미패치. 여덟 세션 전부에 영향이 있고, 파이프로 종료코드가 가려지면 **테스트를 안 돌린 채 "통과" 로 보인다.** 우회(직접 `gradlew test`)는 하지 않는다. — 이 MR 밖 과제 둘: MySQL 컨테이너 5개 분산(§6.3), 도메인별 권한 기준 불일치(§9.2 미해결 항목).

- 브랜치: `be-feature/S15P11E205-229-tank-setting` (기준 `origin/develop` = `9befd0f`)
- 범위: **DB 저장·조회까지.** MQTT 발행은 자리(seam)만 만들고 실제 발행은 하지 않는다.
- 표기: **[확인]** = 파일을 직접 열어 대조함(파일:행 명시) / **[추정]** = 근거는 있으나 미검증 / **[결정필요]** = 관제탑 판단 필요

---

## 1. 사전 조사 — 확인한 사실

### 1.1 DB 현황

**[확인]** `backend/src/main/resources/db/migration/V1__init.sql:204-222` — `tank_setting` 은 PK 가 `tank_id` 하나인 어항당 1행 테이블이다. `auto_control_enabled BOOLEAN NOT NULL DEFAULT TRUE` 가 215행에 있다.

**[확인]** `auto_control_enabled` 를 읽거나 쓰는 **Java 코드는 0건**이다. `backend/src` 전체 grep 결과 `V1__init.sql:215` 한 곳에만 존재한다. 즉 이 컬럼은 지금까지 한 번도 동작에 관여한 적이 없다.

**[확인]** `tank_setting` 행은 **없을 수 있다.** `backend/src/main/java/com/smartfishtank/onboarding/OnboardingRepository.java:122-131` 의 `insertTankSetting` 은 온보딩에서 염도를 받았을 때만 호출된다. `backend/src/test/java/com/smartfishtank/onboarding/OnboardingApiTest.java:88` 의 DisplayName 이 "염도를 빼면 201 이고 tank_setting 행이 생기지 않는다" 로 이 동작을 고정하고 있다.
→ **GET 은 행이 없는 경우를 반드시 정상 처리해야 한다.**

**[확인]** 같은 파일 122-131행은 `INSERT ... ON DUPLICATE KEY UPDATE` 를 `JdbcTemplate` 으로 쓴다. 이 테이블에 대한 기존 접근 방식은 JPA 가 아니라 JdbcTemplate 이다.

### 1.2 하드웨어 계약

**[확인]** `smartFishTank_HW/control_config.py:24-29` — `CONTROL_KEYS = ("temperature", "ph", "ammonia", "waterLevel")`. 지시받은 네 키와 일치한다.

**[확인]** `control_config.py:129-133` — `CONTROL_KEYS` 에 없는 키가 오면 `ValueError("unknown auto-control key: ...")` 를 던진다. 조용히 무시하지 않는다.

**[확인]** `control_config.py:115-122` — 페이로드에 `autoControl` 이 있으면 **그 외 최상위 키가 하나라도 있으면 예외**다. (`unknown_outer` 검사)

**[확인]** `control_config.py:105-108` — 값은 `True`/`False` 만 받는다. `1`/`0`/`"true"` 는 `ValueError`.

**[확인]** `control_config.py:33-38` — `DEFAULT_AUTO_CONTROL` 은 **네 개 모두 `False`**. 주석은 "Safe first boot: ... no actuator runs until a retained backend configuration is received".

**[확인]** `control_config.py:134-135` — 빈 객체는 거부한다(`at least one auto-control key is required`). 부분 페이로드는 허용한다(있는 키만 반영).

### 1.3 MQTT 가 막혀 있는 이유 — 관제탑 지시의 재확인 결과

관제탑이 지목한 두 가지 외에 **세 번째 불일치**를 찾았다. 아래 셋이 전부 독립적으로 발행을 막는다.

**① 토픽이 ACL 에 없다.**
**[확인]** `infra/mosquitto/acl` 전체 66행을 열어 대조했다. `smartfishtank/e205/control/config` 는 **어느 계정 블록에도 없다.** 리포지토리 전체(`infra/`·`backend/`·`docs/`)를 grep 해도 `control/config` 문자열은 `smartFishTank_HW/topics.py:13` 한 곳뿐이다.

**[확인]** 더 나쁜 사실 — `infra/mosquitto/acl:4` 의 헤더가 "EC2 정본 기준일 : 2026-07-24 ← 아직 v1". `acl:44-52` 의 `[v2.0 선반영]` 표시가 붙은 줄들은 **EC2 aclfile 에 아직 없다**고 같은 파일 7-9행이 명시한다. `config/runtime` 쓰기 권한(`acl:52`)도 그 선반영 구간에 있다.
→ 이름을 `config/runtime` 으로 맞춰도 **EC2 에서는 여전히 조용히 버려진다.**

**② Pico 가 구독하지 않는다.**
**[확인]** `smartFishTank_HW/main.py` (develop, 350행) 에 `subscribe` 호출 0건, `topics.CONTROL_CONFIG` 참조 0건, `ControlConfig` import 0건이다. `topics.TELEMETRY` 발행만 한다.
**[확인]** `control_config.py` 를 import 하는 곳은 `smartFishTank_HW/auto_control_runtime.py:4` 하나인데, **`auto_control_runtime` 을 import 하는 파일이 리포지토리에 0건이다.** 즉 자동제어 계층 전체가 펌웨어에서 연결되지 않은 죽은 모듈이다.
**[확인]** 열려 있는 HW 브랜치 4건의 `main.py` 를 각각 꺼내 대조했다 — `hw-fix/S15P11E205-213-auto-control-config-contract`(제목이 바로 이 계약인 브랜치다), `-214`, `-215`, `-217`. **네 브랜치 모두 `subscribe`·`CONTROL_CONFIG`·`ControlConfig` 참조가 0건**이다. `mqtt_client.py:315` 에 `subscribe()` 메서드 자체는 있지만 아무도 부르지 않는다.

**③ (신규 발견) 이름뿐 아니라 페이로드 계약이 다르다.**
**[확인]** `backend/src/main/java/com/smartfishtank/mqtt/MqttTopics.java:176-178` 의 `configRuntime()` 은 `smartfishtank/e205/config/runtime` 을 반환한다. HW 의 `topics.py:5,13` 은 `smartfishtank/e205/control/config` 다 (`config.py:14` 에서 `AQUARIUM_ID = "e205"` 확인).
**[확인]** 그런데 `MqttTopics.java:172-175` 의 javadoc 은 이 토픽의 내용물을 "**어종별 임계값·자동제어·주기 설정**" 으로 정의한다. HW 의 `control_config.py` 는 불리언 4개만 받고 **임계값은 펌웨어 상수로 고정**한다고 명시한다(`control_config.py:12-13`, `DEFAULT_THRESHOLDS` 40-64행).
→ **토픽 이름을 합의해도 페이로드가 합쳐지지 않는다.** 한쪽은 임계값을 내려보내는 통로, 다른 쪽은 임계값을 절대 받지 않는 통로다. 이름 합의 이전에 "임계값을 누가 소유하는가" 를 먼저 정해야 한다.

**지시대로 새 상수는 만들지 않는다.** `MqttTopics` 는 손대지 않는다.

### 1.4 형제 브랜치 마이그레이션 현황

**[확인]** `git ls-tree` 로 각 브랜치의 `backend/src/main/resources/db/migration/` 을 직접 나열했다. `-189`·`-190`·`-194`·`-195`·`-228`·`-230` **전부 새 마이그레이션 파일을 아직 하나도 커밋하지 않았다.** 현재 develop 에 있는 파일은 `V1`, `V2`, `V3`, `V4`, `V20260730_1`, `V20260801_1` 여섯 개뿐이다.

**[추정]** 커밋을 안 했을 뿐 각자 준비 중이라는 것이 관제탑 정보다. 따라서 "지금 비어 있으니 `V20260801_2` 를 써도 된다" 는 **성립하지 않는다** — 넷이 동시에 `_2` 를 고를 수 있다.

**[확인]** `backend/src/main/resources/application.yml:41` — `out-of-order: true`. 같은 파일 37-40행이 "실제 위험은 번호가 아니라 **① 같은 테이블을 두 브랜치가 동시에 ALTER 하는 것**" 이라고 규칙을 적어 두었다.

### 1.5 FE 임계값 논쟁 결론 — 이 MR 과 무관함 확인 (2026-08-02)

관제탑 공지: FE 가 백엔드 기준을 따르기로 했다. 도감 기반 임계값(정상 = 어항 내 어종 도감 범위의 교집합, 주의 = 여유폭 이내, 수온 ±1.0 · pH ±0.3)이 정본이고 앱이 자기 코드를 고친다. `SpeciesThresholdResolver` 는 그대로 유지한다.

**[확인]** 이 설계에 FE 숫자를 전제로 한 부분은 **0건**이다. 되돌릴 것이 없다.
- 이 MR 이 만지는 컬럼은 `auto_control_*` 불리언 4개뿐이다. `tank_setting` 의 `target_temp_min/max`·`target_ph_min/max` 는 **읽지도 쓰지도 않는다.**
- 판정 경로(`alert` 패키지 · `SpeciesThresholdResolver` · `SensorJudge`)는 이 브랜치에서 한 줄도 건드리지 않는다.
- 이 설계서에서 "임계값" 이 나오는 곳(§1.3 ③ · §5-2)은 **숫자가 아니라 MQTT 페이로드에 임계값을 싣느냐** 의 문제다.

**다만 §5-2 의 결론이 한 단계 선명해졌다.** 나는 "임계값을 누가 소유하는가가 선결" 이라고 적었는데, 이번 결론이 그 답을 준다 — **판정 임계값은 BE 가, 제어 동작점은 HW 펌웨어 상수가 소유한다. 서로 다른 층이라 주고받을 것이 없다.** 그렇다면 `MqttTopics.configRuntime()` javadoc 의 "어종별 임계값을 내려보낸다"(`MqttTopics.java:172-175`) 쪽이 낡은 서술이고, "임계값은 펌웨어 상수로 고정"(`control_config.py:12-13`) 쪽이 맞다. 토픽 계약을 정리할 때 **HW 쪽을 BE 에 맞추는 게 아니라 BE javadoc 을 HW 에 맞춰야 한다.** (이 MR 범위 밖 — `MqttTopics` 는 손대지 않는다.)

---

## 2. 설계

### 2.1 엔드포인트

```
GET /api/v1/tanks/{tankId}/settings
PUT /api/v1/tanks/{tankId}/settings
```

헤더 `X-User-Id` (필수). `backend/src/main/java/com/smartfishtank/livestock/LivestockController.java:44` 와 동일한 임시 신원 방식이다.

**[확인]** `backend/src/main/java/com/smartfishtank/common/config/SecurityConfig.java:45` 에 `/api/v1/tanks/**` 가 이미 `PUBLIC_PATHS` 로 열려 있다. **SecurityConfig 는 수정하지 않는다.**

### 2.2 요청 · 응답 모양

요청 (PUT):
```json
{ "autoControl": { "temperature": true, "ph": false, "ammonia": true, "waterLevel": false } }
```

응답 (GET · PUT 공통, 공통 래퍼 `ApiResponse` 안):
```json
{ "success": true,
  "data": { "autoControl": { "temperature": true, "ph": false, "ammonia": true, "waterLevel": false } } }
```

**`data` 의 최상위 키는 `autoControl` 하나로 고정한다. `updatedAt` 같은 것을 나중에 옆에 붙이지 마라** — 근거는 §3 반박 1.

### 2.3 오류

| 상황 | 응답 |
|---|---|
| 어항 없음 | 404 `T001 TANK_NOT_FOUND` |
| 내 어항 아님 | 403 `T002 TANK_FORBIDDEN` |
| 네 키 중 하나라도 빠짐 / null | 400 `C001 INVALID_INPUT_VALUE` |
| `X-User-Id` 헤더 없음 | 400 (`ServletRequestBindingException` → `GlobalExceptionHandler`) |
| `tank_setting` 행 없음 (GET) | **200 + 네 개 모두 `false`** (§3 반박 11) |

`ErrorCode` 는 **새로 추가하지 않는다.** `TANK_NOT_FOUND`·`TANK_FORBIDDEN`·`INVALID_INPUT_VALUE` 가 이미 있고(`common/exception/ErrorCode.java`), enum 은 중복 추가 시 머지 충돌이 아니라 컴파일 오류가 난다(같은 파일 주석의 경고).

### 2.4 마이그레이션

파일명: **`V20260802_229__tank_setting_split_auto_control.sql`**

> **2026-08-02 관제탑 규칙 확정** — 마이그레이션 파일명은 `V20260802_<티켓번호>__<설명>` 하나로 통일한다.
> 순번 방식(`_1`, `_2`)은 여덟 세션이 동시에 도는 상황에서 서로 무엇을 썼는지 알 방법이 없어 반드시 충돌한다.
> 티켓 번호는 세상에 하나뿐이라 겹치지 않는다. (`-189` → `V20260802_189__alert_read`,
> `-190` → `V20260802_190__user_notification_setting`, `-228` → `V20260802_228__sensor_reading_received_at_index`)
>
> 나는 날짜만 `20260801` → `20260802` 로 맞췄다. **이 브랜치에는 아직 마이그레이션 파일이 없어**
> (`git status` 확인 — untracked 는 이 설계서뿐) 이름을 바꿀 파일도, 로컬 DB 에서 지울
> `flyway_schema_history` 행도 없다.

```sql
ALTER TABLE tank_setting
  ADD COLUMN auto_control_temperature BOOLEAN NOT NULL DEFAULT FALSE AFTER auto_control_enabled,
  ADD COLUMN auto_control_ph          BOOLEAN NOT NULL DEFAULT FALSE AFTER auto_control_temperature,
  ADD COLUMN auto_control_ammonia     BOOLEAN NOT NULL DEFAULT FALSE AFTER auto_control_ph,
  ADD COLUMN auto_control_water_level BOOLEAN NOT NULL DEFAULT FALSE AFTER auto_control_ammonia;
```

- **버전에 티켓번호를 박는다.** `V20260801_1` 은 이미 머지된 알림 엔진 것이라 피했고, `_2` 는 여러 세션이 동시에 고를 수 있다. `_229` 는 **각자 자기 티켓번호를 쓰면 충돌이 구조적으로 불가능**하다. Flyway 버전은 `20260802.229` 로 파싱되어 이미 적용된 `20260801.1` 뒤에 온다.
- **`auto_control_enabled` 는 이번에 DROP 하지 않는다.** 근거는 §3 반박 4.
- **기본값은 네 개 모두 `FALSE`**, 백필 없음. 근거는 §3 반박 5.
- 컬럼명은 스네이크케이스로 눕히되 JSON 키와 1:1 대응이 눈에 보이게 둔다 (`waterLevel` ↔ `auto_control_water_level`).

### 2.5 코드 구조

새 패키지 `com.smartfishtank.tanksetting` (기존 `livestock`·`onboarding` 과 같은 평평한 구조).

| 파일 | 역할 |
|---|---|
| `TankSettingController.java` | GET·PUT 두 개. `@RequestHeader("X-User-Id")`, `@RequestBody @Valid` |
| `TankSettingService.java` | 소유권 검사 → 조회/upsert → 발행 seam 호출 |
| `TankSettingRepository.java` | `JdbcTemplate`. 소유권 조회 · 자동제어 4열 SELECT · upsert |
| `AutoControlSettings.java` | `record(Boolean temperature, Boolean ph, Boolean ammonia, Boolean waterLevel)` — 요청·응답 공용 |
| `TankSettingResponse.java` | `record(AutoControlSettings autoControl)` |
| `TankSettingUpdateRequest.java` | `record(@NotNull @Valid AutoControlSettings autoControl)` |
| `TankSettingPublisher.java` | **no-op seam.** 실제 발행 없음 |

**JPA 엔티티를 만들지 않고 `JdbcTemplate` 을 쓴다.** 근거는 §3 반박 3.

**필드는 `Boolean` + `@NotNull` 이다. `boolean` 이 아니다.** 근거는 §3 반박 2.

소유권 검사는 `LivestockService.java:101-108` 의 `verifyTankOwner` 와 같은 모양이다 — 어항이 없으면 404, 주인이 아니면 403, **생물/설정 조회보다 먼저** 호출한다. 쿼리는 `TankLivestockRepository.java:40-41` 와 같은 네이티브 `SELECT owner_id FROM tank WHERE tank_id = ?` 를 새 리포지토리에 둔다 (다른 도메인 리포지토리를 주입받지 않는다 — 그쪽 주석 35-38행이 "tank 도메인이 구현되면 교체할 것" 이라고 이미 임시임을 밝히고 있다).

### 2.6 MQTT seam

```java
@Component
public class TankSettingPublisher {

    /**
     * 자동제어 설정을 하드웨어에 내려보낼 자리. 지금은 아무것도 하지 않는다.
     *
     * 발행을 못 하는 이유가 셋이다(2026-08-01 실측, S15P11E205-229):
     *   ① EC2 aclfile 정본에 smartfishtank/e205/control/config 가 없다.
     *      backend_e205 에 쓰기 권한이 없어 발행이 조용히 버려진다.
     *      (infra/mosquitto/acl 로컬 사본에도 없고, 그 파일 4행이 EC2 정본은 아직 v1 이라고 적고 있다.)
     *   ② Pico 펌웨어 main.py 에 subscribe 호출이 0건이다. 열려 있는 HW 브랜치 4건
     *      (-213/-214/-215/-217) 도 마찬가지다. 받을 쪽이 준비되지 않았다.
     *   ③ 우리 MqttTopics.configRuntime() 은 config/runtime 을, HW topics.py 는 control/config 를
     *      쓴다. 이름이 다를 뿐 아니라 페이로드 계약도 다르다 —
     *      configRuntime 은 "어종별 임계값" 을 포함하는데 control_config.py 는 임계값을
     *      펌웨어 상수로 고정하고 불리언 4개만 받는다. 이름 합의가 끝나기 전이라
     *      새 상수를 만들지 않는다.
     *
     * ACL 이 열리고 펌웨어가 구독을 붙이면 이 메서드 본문에 한 줄을 넣는다:
     *   mqttClientManager.publish(<합의된 토픽>, objectMapper.writeValueAsString(payload), true);
     * 페이로드는 {"autoControl":{...}} 그대로다. retained=true 여야 Pico 재부팅 시 복원된다.
     */
    public void publishAutoControl(Long tankId, AutoControlSettings settings) {
        // 의도적 no-op — 위 주석 참조.
    }
}
```

인터페이스 + 구현체로 나누지 않는다. 구현이 하나뿐인 인터페이스는 지금 아무것도 사지 못한다.

**호출 위치**: `@Transactional` 메서드 **바깥**에서 부른다. 근거는 §3 반박 9.

### 2.7 테스트

`backend/src/test/java/com/smartfishtank/tanksetting/TankSettingApiTest.java` — `@SpringBootTest` + `MockMvc` + Testcontainers MySQL. 프로퍼티는 `OnboardingTestSupport` 와 **글자 그대로 동일**하게 둔다(`ddl-auto=validate`, `flyway.enabled=true`, `mqtt.enabled=false`, `fcm.enabled=false`) — 하나라도 다르면 스프링 컨텍스트 캐시가 갈라져 MySQL 컨테이너가 하나 더 뜬다.

| # | 케이스 | DisplayName |
|---|---|---|
| 1 | 행 없는 어항 GET | `설정 행이 없는 어항도 200 이고 자동제어가 전부 false 다` |
| 2 | PUT → GET 왕복 | `PUT 으로 저장한 네 값이 GET 에 그대로 나온다` |
| 3 | PUT 이 행을 만든다 | `설정 행이 없어도 PUT 이 upsert 로 행을 만든다` |
| 4 | 키 누락 | `autoControl 에 키가 하나라도 빠지면 400 이다` |
| 5 | 응답 모양 고정 | `응답 data 의 최상위 키는 autoControl 하나뿐이고 그 안은 정확히 네 키다` |
| 6 | 남의 어항 | `남의 어항 설정을 바꾸려 하면 403 이다` |
| 7 | 없는 어항 | `없는 어항이면 404 다` |
| 8 | 헤더 누락 | `X-User-Id 가 없으면 400 이다` |

**5번이 이 MR 의 핵심 방어선이다.** `MqttTopics` 를 `MqttTopicsTest` 가 리터럴로 고정하는 것과 같은 이유로, FE·HW 합의 페이로드를 리터럴로 고정한다.

### 2.8 실행 규칙 — 랩탑 메모리 한계 (2026-08-02 관제탑 공지)

랩탑 총 메모리 5.8G 중 여유 1.8G. 여덟 세션 동시 진행 + MySQL·Redis·MQTT 컨테이너 상주 + Gradle 데몬 2개. **`gradlew test` 는 Testcontainers 가 자기 몫의 MySQL 을 새로 띄우므로 여러 세션이 동시에 하면 랩탑이 멎는다.**

1. **`gradlew test` · `bootRun` 은 실행 전 반드시 관제탑에 알린다.** 순서를 잡아준다.
2. 컴파일만 볼 때는 **`gradlew compileJava` / `compileTestJava`** — 컨테이너를 안 띄운다.
3. 부분 테스트는 **`gradlew test --tests '*TankSettingApiTest'`** 로 좁힌다. 전체 테스트는 마지막 한 번만.
4. 로컬 MQTT 브로커는 **1883 포트 하나를 여러 세션이 공유한다.** 발행 테스트를 하면 다른 세션이 그 메시지를 본다 (`-195`·`-231`·`-232` 주의).

**이 MR 은 4번에 대해 구조적으로 안전하다** — `TankSettingPublisher` 가 no-op 이라 이 브랜치는 브로커에 **한 건도 발행하지 않는다.** 테스트 프로퍼티도 `mqtt.enabled=false` 라 클라이언트가 연결조차 하지 않는다.

**1·3번 비용을 줄이려고 §2.7 에서 테스트 프로퍼티를 `OnboardingTestSupport` 와 글자 그대로 같게 맞췄다.** 스프링 컨텍스트 캐시를 공유하므로 온보딩 테스트와 **같은 MySQL 컨테이너 하나**를 재사용한다. 프로퍼티가 한 글자라도 다르면 컨테이너가 하나 더 뜬다 — 지금 상황에서는 그게 곧 랩탑 정지다. Redis 는 Testcontainers 대상이 아니고(온보딩 테스트도 컨테이너를 띄우지 않는다) 이 MR 이 Redis 를 쓰지 않으므로 추가 컨테이너는 없다.

---

## 3. 설계 검증 — 반박 시도와 결과

설계를 쓴 관점("네 컬럼으로 나누고 CRUD 를 붙인다")이 아니라 **"이 설계가 언제 깨지는가" 관점**에서 반박했다. 12건 중 **3건이 설계를 바꿨고**(2·3·5), 2건이 관제탑 결정 사항으로 올라갔고(4·6), 나머지는 기록으로 남긴다.

### 반박 1 — "응답에 `updatedAt` 을 넣는 게 당연하지 않나?" → **설계 유지, 명시적 금지로 승격**
FE 가 "언제 바뀐 설정인지" 를 물으면 자연스럽게 `data.updatedAt` 을 붙이게 된다. 그런데 `control_config.py:115-122` 는 `autoControl` 이 있는 페이로드에 **다른 최상위 키가 하나라도 있으면 예외**를 던진다. 지금은 발행을 안 하니 안 터지지만, ACL 이 열려 "응답 body 를 그대로 retained 발행" 하는 순간 하드웨어가 죽는다. 그 시점에 이 결정을 기억할 사람이 없다.
→ §2.2 에 금지 문장을 넣고, 테스트 5번으로 기계가 강제하게 했다.

### 반박 2 — "`boolean` 이면 되지 왜 `Boolean` 인가?" → **설계 변경**
`record(boolean temperature, ...)` 로 두면 JSON 에서 `temperature` 가 **빠진 요청이 400 이 아니라 `false` 로 저장된다.** `@NotNull` 은 primitive 에 걸어도 무의미하다(절대 null 이 아니다). 자동제어를 켜 둔 사용자가 FE 버그로 키 하나 빠뜨린 요청을 보내면 그 기능이 조용히 꺼진다. 물 온도 제어에서 이건 사고다.
→ 전부 boxed `Boolean` + 각 컴포넌트에 `@NotNull`, 그리고 `TankSettingUpdateRequest.autoControl` 에 `@NotNull @Valid`(`@Valid` 가 없으면 중첩 record 안까지 검증이 내려가지 않는다).

### 반박 3 — "다른 도메인은 JPA 엔티티를 쓰는데 왜 `JdbcTemplate` 인가?" → **설계 변경(JPA → JdbcTemplate)**
처음엔 `livestock` 을 따라 JPA 엔티티를 쓰려 했다. 세 가지에 걸린다.
1. **같은 테이블을 이미 `JdbcTemplate` 이 쓰고 있다** — `OnboardingRepository.java:122-131`. 한 테이블에 두 가지 접근 방식이 생기면 나중에 누가 어느 쪽 캐시를 보는지 추적 불가능해진다.
2. `spring.jpa.hibernate.ddl-auto=validate` 인데(`application.yml:20`) **MySQL `BOOLEAN`(=`TINYINT(1)`) 컬럼을 매핑한 엔티티 선례가 코드베이스에 0건이다** [확인 — 기존 `@Entity` 전체 grep]. Hibernate 의 `Boolean` ↔ `TINYINT(1)` validate 통과 여부는 **[추정]** 이고, 틀리면 부팅 자체가 막힌다. 굳이 여기서 확인할 이유가 없다.
3. upsert 가 SQL 로는 한 문장(`INSERT ... ON DUPLICATE KEY UPDATE`)인데 JPA 로는 `findById` → `orElseGet(new)` → `save` 이고, 그 사이 `tank_setting` 의 **내가 소유하지 않은 12개 컬럼**(`baseline_salinity`, `alert_config` 등)을 엔티티에 매핑할지 말지를 계속 결정해야 한다. `-190` 이 `alert_config` 를 건드리면 그 결정이 또 흔들린다.

### 반박 4 — "`auto_control_enabled` 를 남겨 두면 진실이 둘이 된다. 지금 DROP 해야 하지 않나?" → **[결정필요-1]. 남기는 쪽을 권고**
반박이 옳다. 남기면 `auto_control_enabled=TRUE`(V1 기본값)와 새 네 컬럼 `FALSE` 가 공존해 서로 다른 답을 준다.
그런데 `application.yml:37-40` 의 Flyway 규칙은 **③ "빼기는 develop 참조 0건을 확인한 뒤에만"** 이면서 동시에 **② "더하기를 먼저 흘려보낸다"** 다. 참조는 확실히 0건이지만(§1.1), **`-189`/`-190`/`-195`/`-228` 이 아직 마이그레이션을 커밋조차 안 한 상태**라(§1.4) 그들이 이 컬럼을 쓸지 **알 수 없다**. DROP 은 되돌릴 수 없고 ADD 는 되돌릴 수 있다.
→ **이번엔 ADD 만. DROP 은 네 MR 이 다 머지된 뒤 후속 티켓으로.** 마이그레이션 파일 주석에 "이 컬럼은 -229 에서 폐기됨, 읽지 말 것" 을 남긴다.

### 반박 5 — "기존 행을 `auto_control_enabled` 값으로 백필해야 데이터를 잃지 않는다" → **설계 변경(백필 안 함)**
"데이터 보존" 처럼 들리지만, 보존할 데이터가 없다. `auto_control_enabled` 는 **어떤 코드도 쓴 적이 없는 컬럼**이라 지금 들어 있는 `TRUE` 는 사용자의 의사가 아니라 V1 의 `DEFAULT TRUE` 다. 그걸 백필하면 **아무도 켠 적 없는 자동제어 4종이 켜진 것처럼 보인다.**
반대로 `FALSE` 로 통일하면 세 지점의 규칙이 하나가 된다 — 새 컬럼 기본값, 백필값, 그리고 **행이 아예 없을 때 GET 이 주는 값**(§2.3). "설정한 적 없음 = 꺼짐". 이건 `control_config.py:31-38` 의 `DEFAULT_AUTO_CONTROL`(전부 `False`, "Safe first boot") 과도 정확히 일치한다.
현재 어느 쪽을 골라도 **런타임 영향은 0**이다 — 이 값을 읽는 코드가 아직 없고 발행도 안 하기 때문이다. 그래서 일관성이 이긴다.

### 반박 6 — "파일명만 안 겹치면 되는 것 아닌가?" → **[결정필요-5]. 진짜 위험은 파일명이 아니다**
`application.yml:37-40` 이 직접 적어 둔 대로, `out-of-order: true` 상태에서 파일명 충돌은 머지 충돌로 드러나서 **시끄럽게 실패**한다. 조용히 깨지는 건 **① 같은 테이블을 두 브랜치가 동시에 ALTER** 하는 경우다.
`tank_setting` 에는 `alert_config JSON` 컬럼이 있다(`V1__init.sql:216`). **`-190` 은 "notification-settings" 다.** 알림 설정을 `tank_setting.alert_config` 에 넣는다면 나와 같은 테이블을 동시에 ALTER 하게 된다.
→ 나 혼자 판단할 수 없다. **관제탑이 `-190` 에 확인해야 한다.**

### 반박 7 — "`V20260801_2` 로 충분하다" → **설계 유지(이슈번호 사용)**
`-189`/`-190`/`-195`/`-228` 중 둘 이상이 오늘 마이그레이션을 낸다면 `_2` 를 고를 확률이 가장 높다. 넷 다 "겹치지 않게 잡아라" 는 같은 지시를 받았다면 더욱 그렇다. 이슈번호는 **정의상 유일**하다.
반박의 반박: "`_229` 는 날짜 뒤 순번처럼 안 보여서 헷갈린다" — 맞다. 그래서 파일명 본문(`__tank_setting_split_auto_control`)과 파일 상단 주석에 의도를 적는다. 헷갈림은 주석으로 고칠 수 있고, 충돌은 못 고친다.

### 반박 8 — "토픽에 `tankId` 가 없는데 어항별 설정 API 를 만드는 게 말이 되나?" → **진짜 부채. 기록으로 남김**
**[확인]** `MqttTopics.java:19` — `BASE = "smartfishtank/e205"` 이고, javadoc 9-10행이 "`e205` 는 팀 코드다. `tank_id` 와 무관하며 어항이 여러 개가 되어도 이 자리는 바뀌지 않는다" 고 못박는다. HW 쪽도 `topics.py:5` 가 `AQUARIUM_ID` 하나를 쓴다.
→ 어항이 2개가 되는 순간 **마지막 PUT 이 전체 어항의 하드웨어 설정을 덮어쓴다.** 지금 발행을 안 해서 드러나지 않을 뿐, 발행을 붙이는 순간 터진다. DB 는 어항별로 정확히 나뉘므로 **이 MR 자체는 옳다.** 발행을 붙이는 쪽이 토픽 계약을 먼저 고쳐야 한다.

### 반박 9 — "no-op 인데 어디서 부르든 상관없지 않나?" → **설계 확정(트랜잭션 바깥)**
지금은 상관없다. 문제는 이 seam 의 목적이 "나중에 한 줄만 붙이면 되게" 인데, `@Transactional` 안에 두면 **그 한 줄을 붙이는 순간 롤백돼도 이미 발행된 상태**가 된다. retained 발행이라 잘못된 값이 브로커에 영구히 남는다. 자리를 잘못 잡으면 seam 이 오히려 함정이 된다.
→ 서비스에 `@Transactional` 저장 메서드와 그것을 부르는 비트랜잭션 메서드를 나누고, 발행은 바깥에서 부른다.

### 반박 10 — "Jackson 이 알아서 검증해 주지 않나?" → **불일치 기록**
Spring Boot 기본 Jackson 은 `"temperature": 1` 이나 `"temperature": "true"` 를 **`Boolean.TRUE` 로 강제 변환**한다. `control_config.py:105-108` 은 이런 값을 거부한다. 즉 **BE 가 HW 보다 느슨하다** — BE 를 통과한 값이 HW 에서 터질 수 있다.
발행이 없는 지금은 무해하고, 이걸 막으려면 ObjectMapper 전역 설정을 건드려야 해서 이 MR 범위를 넘는다. **기록만 남긴다.**
같은 맥락에서 **모르는 키**(`"salinity": true`)는 Spring Boot 기본값(`FAIL_ON_UNKNOWN_PROPERTIES=false`)상 조용히 무시된다. HW 는 예외를 던진다(`control_config.py:129-133`). 이것도 같은 방향의 불일치다.

### 반박 11 — "행이 없으면 404 가 정직하지 않나?" → **설계 확정(200 + 기본값)**
정직해 보이지만 틀렸다. `tank_setting` 행은 **온보딩에서 염도를 넣은 어항에만 생긴다**(§1.1, `OnboardingApiTest.java:88` 로 고정된 동작). 404 를 주면 **염도를 건너뛴 사용자는 설정 화면 자체를 열 수 없다.** 그리고 어항은 존재하므로 404(`TANK_NOT_FOUND`)는 의미도 틀렸다.
→ 200 + 네 개 `false`. GET 은 행을 만들지 않는다(읽기가 쓰기를 하면 안 된다). PUT 이 upsert 로 만든다.

### 반박 12 — "PUT 은 쓰기인데 인증이 헤더 하나면 되나?" → **범위 밖. 기록으로 남김**
**[확인]** `SecurityConfig.java:45` 에서 `/api/v1/tanks/**` 가 `permitAll` 이고, 같은 파일 44행이 "임시: 사용자 인증(-58) 구현 전까지 개방" 이라고 밝힌다. 즉 `X-User-Id` 헤더 값만 바꾸면 남의 어항 설정을 바꿀 수 있다.
프로젝트 전역의 임시 상태이고 `-58`/`-192` 가 소유한다. 다만 기존 공개 API 대부분이 읽기인 데 비해 **이건 하드웨어 동작을 바꾸는 쓰기**라는 점은 다르다. -58 진행 시 우선순위 근거로 쓰라고 기록한다.

---

## 4. 결정필요 목록

| # | 항목 | 내 권고 |
|---|---|---|
| 1 | `auto_control_enabled` 를 이번에 DROP 할 것인가 | **남긴다.** ADD 만 하고 DROP 은 형제 MR 머지 후 후속 티켓 (반박 4) |
| 2 | ~~마이그레이션 파일명 방식~~ | **해결됨 (2026-08-02).** 관제탑이 `V20260802_<티켓번호>__<설명>` 으로 전사 통일. 내 권고(티켓번호를 버전에 박기)와 같고 날짜만 `20260802` 로 맞췄다 → `V20260802_229__tank_setting_split_auto_control.sql` |
| 3 | 새 컬럼 기본값·백필을 전부 `FALSE` 로 (기존 `TRUE` 를 백필하지 않음) | **FALSE 통일.** HW `DEFAULT_AUTO_CONTROL` 과 일치 (반박 5) |
| 4 | PUT 을 전체 교체(네 키 필수)로 할지, 부분 갱신 허용할지 | **네 키 필수.** PUT 은 교체 의미이고, 부분 허용은 "false" 와 "미지정" 이 구분 안 된다 (반박 2) |
| 5 | **`-190`(notification-settings) 이 `tank_setting` 을 ALTER 할 계획인지** | **관제탑이 확인해야 한다.** Flyway 규칙 ① 위반 여부 — 이 MR 의 유일한 차단 요소 (반박 6) |

## 5. 관제탑 보고용 — 계약 불일치 3건

1. **`MqttTopics.configRuntime()` = `smartfishtank/e205/config/runtime`** vs **HW `topics.py:13` = `smartfishtank/e205/control/config`**. 이름이 다르다. 지시대로 새 상수를 만들지 않았고 `MqttTopics` 를 수정하지 않았다.
2. **같은 두 토픽의 페이로드 계약도 다르다.** `MqttTopics.java:172-175` 는 "어종별 임계값·자동제어·주기" 를 싣는다고 하고, `control_config.py:12-13` 은 임계값을 펌웨어 상수로 고정하며 불리언 4개만 받는다고 한다. **이름을 합의해도 합쳐지지 않는다** — "임계값을 누가 소유하는가" 가 선결이다.
3. **EC2 aclfile 정본은 아직 v1 이다** (`infra/mosquitto/acl:4`). `control/config` 가 없는 것뿐 아니라 `config/runtime` 도 EC2 에는 없다(`acl:7-9` 의 `[v2.0 선반영]` 표기). **ACL 을 여는 작업은 `control/config` 한 줄 추가가 아니라 v2.0 전체 반영이다.**

부가: **토픽에 어항 식별자가 없다**(반박 8). 어항 2대 이상에서는 어항별 설정을 발행할 수단 자체가 없다.

---

## 6. 구현 기록 (2026-08-02)

### 6.1 만든 파일

| 파일 | 비고 |
|---|---|
| `db/migration/V20260802_229__tank_setting_split_auto_control.sql` | ADD COLUMN 4개. DROP 없음, 백필 없음 |
| `tanksetting/AutoControlSettings.java` | `Boolean` ×4 + `@NotNull`, `allOff()` |
| `tanksetting/TankSettingResponse.java` | 최상위 키 1개 고정 |
| `tanksetting/TankSettingUpdateRequest.java` | `@NotNull @Valid` 중첩 |
| `tanksetting/TankSettingRepository.java` | `JdbcTemplate`. 소유권·조회·upsert |
| `tanksetting/TankSettingService.java` | 소유권 검사 → upsert → afterCommit 발행 자리 |
| `tanksetting/TankSettingPublisher.java` | **no-op.** 막힌 이유 3건을 javadoc 에 기록 |
| `tanksetting/TankSettingController.java` | GET·PUT |
| `test/tanksetting/TankSettingApiTest.java` | 11 케이스 (**아직 실행 안 함**) |

`SecurityConfig`·`ErrorCode`·`MqttTopics` 는 **한 줄도 고치지 않았다.**

**검증**: `./gradlew compileTestJava` → `BUILD SUCCESSFUL in 6s`. 경고 2건은 기존 파일(`FcmSender`, `AlertPipelineLoopTest`)이고 이 MR 과 무관하다.
**테스트는 돌리지 않았다** — 관제탑 대기 중(§2.8).

### 6.2 구현하다 찾은 결함 — 자기호출로 트랜잭션이 통째로 사라질 뻔했다

설계 §3 반박 9 는 "발행을 트랜잭션 바깥에서 불러라" 였다. 처음 구현은 이렇게 했다.

```java
public TankSettingResponse updateSettings(...) {    // 트랜잭션 없음
    TankSettingResponse saved = saveSettings(...);  // ← 자기호출
    publisher.publishAutoControl(...);
}
@Transactional
protected TankSettingResponse saveSettings(...) { ... }
```

**이러면 `saveSettings` 에 트랜잭션이 아예 안 걸린다.** 같은 클래스 안의 호출(`this.xxx()`)은 스프링 프록시를 거치지 않아 `@Transactional` 이 무시된다. 설계 문서만 봐서는 안 보이고, 컴파일도 테스트도 통과한다 — "트랜잭션이 걸렸다고 믿는" 상태가 조용히 만들어진다.

**고친 방법**: `updateSettings` 에 `@Transactional` 을 걸고, 발행은 `TransactionSynchronization.afterCommit()` 에 등록했다. 커밋에 성공했을 때만 실행되고 롤백되면 호출 자체가 없다. 반박 9 의 목적(롤백됐는데 retained 메시지는 나간 상태를 막는다)을 자기호출 함정 없이 달성한다.

### 6.3 [결정필요-6] MySQL 컨테이너가 이미 4개다 — 내 것이 5번째

**[확인]** 테스트 소스에서 `MySQLContainer` 를 각자 띄우는 클래스가 이미 넷이다.

| 클래스 | 방식 |
|---|---|
| `onboarding/OnboardingTestSupport` | static 싱글턴 |
| `onboarding/OnboardingSensorTankFallbackTest` | static 싱글턴 (상태 오염 때문에 일부러 분리) |
| `alert/AlertPipelineLoopTest` | static 싱글턴 |
| `notification/repository/PushTokenRepositoryTest` | `@Container` |
| ~~`tanksetting/TankSettingApiTest`~~ | **철회 — §7.3 참조. 내 테스트는 컨테이너를 추가하지 않는다** |

`withReuse` 를 쓰는 곳은 없다. 여유 1.5G 짜리 랩탑에서 "어젯밤 WSL 이 멎은" 사건의 구조적 원인이 이것일 가능성이 높다(**[추정]** — 어젯밤 상황을 직접 보지 못했다).

**내가 그 넷 중 어느 것도 재사용할 수 없다고 봤던 이유**: `OnboardingTestSupport` 가 package-private 이라 다른 패키지에서 상속할 수 없다. 공용 바탕 클래스를 만들고 네 클래스를 다 옮기는 것은 세 도메인(-221·-186·-117)의 파일을 동시에 고치는 일이라 병렬 세션과 충돌 위험이 크다고 판단해 하지 않았다.

→ **§7.3 에서 내 몫은 해결했다** (테스트를 `onboarding` 패키지로 옮겨 상속). 다만 **네 클래스를 하나로 합치는 정리는 여전히 남아 있고**, 그건 관제탑이 별도 티켓으로 한 세션에 몰아 주는 편이 안전하다.

### 6.4 결정필요 반영 상태

1·3·4 는 **내 권고대로 구현했다.** 셋 다 뒤집기 쉽다 — 1은 마이그레이션에 `DROP COLUMN` 한 줄 추가, 3은 같은 파일의 `DEFAULT FALSE` 와 백필 문장, 4는 `AutoControlSettings` 의 `@NotNull` 네 줄. 관제탑이 다르게 정하면 그때 바꾼다.

5는 미해결이지만 **파일을 쓰는 것 자체는 안전하다** — 마이그레이션은 아직 어떤 DB 에도 적용하지 않았고(`gradlew test`·`bootRun` 미실행) 커밋도 하지 않았다.

---

## 7. develop 이동 대조 — S15P11E205-190 머지 (2026-08-02)

`origin/develop` = `d430b46` (머지 커밋), 기능 커밋 `8703329`. 내 브랜치 기준은 여전히 `d0308bc` 다.
**리베이스하지 않았다** — 관제탑 지시대로 구현·테스트·커밋이 끝난 뒤에 한다. `git fetch` 로 읽기만 했다(작업 트리 무변경).

### 7.1 [결정필요-5] 해결 — -190 은 `tank_setting` 을 건드리지 않았다

**[확인]** `V20260802_190__user_notification_setting.sql` 을 직접 열었다. `CREATE TABLE user_notification_setting` 하나뿐이고 `tank_setting` 에 대한 ALTER 가 없다. 그 파일 주석이 이유를 명시한다 — *"어항 단위가 아니라 사용자 단위다 … `tank_setting.alert_config` 를 쓰지 않고 새 테이블을 만든다"*.

→ **Flyway 규칙 ①(같은 테이블 동시 ALTER) 위반이 없다. 이 MR 의 유일한 차단 요소가 풀렸다.**
버전도 `20260802.190` 과 `20260802.229` 로 서로 다르고, 둘 다 순수 "더하기" 라 순서와 무관하다.

### 7.2 내 코드와의 접점 — 없음

**[확인]** -190 이 바꾼 다섯 파일(`AlertNotifier`·`PushType`·`PushTokenRepository`·`OnboardingService`·`AlertNotifierTest`) 중 **내가 import 하는 것은 하나도 없다.** 내 `com.smartfishtank` import 는 `common.exception.BusinessException`·`ErrorCode`·`common.response.ApiResponse` 셋뿐이고 전부 -190 의 변경 대상이 아니다. 시그니처가 크게 바뀐 `AlertNotifier` 는 이 MR 과 무관하다.

**[확인]** 다만 `OnboardingService` 변경은 **내 전제와 맞닿아 있어 직접 대조했다.** 이 MR 은 "`tank_setting` 행은 없을 수 있다" 를 전제로 GET 기본값·PUT upsert 를 설계했다. -190 의 diff 를 보니 추가된 것은 `notificationSettingService.createDefaults(userId)` 한 줄이고, `if (request.salinity() != null) repository.insertTankSetting(...)` 은 **그대로다.**
→ **전제 유효.** 설계·구현 모두 수정할 것이 없다.

**[확인]** 파일 충돌도 없다. -190 이 만진 16개 파일과 내가 만든 9개 파일이 하나도 겹치지 않는다. `docs/be/` 디렉터리는 공유하지만 파일명이 달라(`-190-notification-settings-design.md` vs `-229-tank-setting-design.md`) 충돌하지 않는다 — 오히려 내가 고른 문서 위치가 관례로 굳었다.

### 7.3 -190 이 만든 선례를 받아 테스트를 옮겼다 — 컨테이너 추가 0

**[확인]** -190 의 `NotificationSettingApiTest` 는 `com.smartfishtank.onboarding` 패키지에서 `OnboardingTestSupport` 를 상속한다. 그 javadoc 이 이유를 적어 두었다 — *"새 `@SpringBootTest` 를 만들면 MySQL 컨테이너가 하나 더 뜬다"*. §6.3 에서 내가 "재사용할 방법이 없다" 고 본 문제를, 같은 상황의 다른 세션이 **패키지 배치로** 풀었다.

→ 내 `TankSettingApiTest` 를 `com.smartfishtank.tanksetting` 에서 **`com.smartfishtank.onboarding` 으로 옮기고 `OnboardingTestSupport` 를 상속하도록 고쳤다.** 자체 `@SpringBootTest`·`MySQLContainer`·`@Autowired` 를 전부 걷어냈다.

- **컨테이너 증가 0.** 온보딩 테스트들과 컨텍스트·컨테이너를 그대로 공유한다.
- 배치가 어색해 보이지만 develop 에 이미 선례가 있고, 검증 대상이 실제로 온보딩과 맞닿아 있다 — `tank_setting` 행은 온보딩이 만들고, 이 API 는 그 행이 <b>없는</b> 경우를 처리한다.
- **[확인]** 온보딩 테스트들의 행 수 검증은 전부 메서드 안 before/after 차분이다(`OnboardingApiTest:48`·`OnboardingLoopTest:43,58`·`OnboardingSensorTankFallbackTest:123-136`). 내가 남긴 사용자·어항 행이 그쪽 기대값을 흔들지 않는다.

**같은 김에 규약 위반 하나를 고쳤다** — 테스트 메서드명이 한국어였다(`저장한_값이_그대로_조회된다` 등). "식별자는 전부 영어, 한국어는 주석과 DisplayName 에만" 규칙에 맞춰 11개를 전부 영어로 바꿨다. `@DisplayName` 의 한국어는 그대로다.

**재검증**: `./gradlew compileTestJava` → `BUILD SUCCESSFUL in 3s`.

---

## 8. 🔴 공유 도구 결함 — `/tmp/e205/runtest.sh` 가 테스트를 돌리지 않는다 (2026-08-02)

**[확인]** 이 스크립트로 테스트를 돌렸는데 **Gradle 이 실행되지 않았다.**

증거 셋:
1. 출력이 `[lock] 획득 — 테스트 시작 11:14:56` 에서 끊겼다. 그다음 줄인 `[lock] 해제` 가 없다.
2. Gradle 출력이 한 줄도 없다.
3. `backend/build/test-results/` 와 `backend/build/reports/tests/` 가 **존재하지 않는다.** test 태스크가 시작조차 안 했다.

### 원인 — `pkill -f` 가 자기 부모를 죽인다

```bash
exec flock -w 3600 /tmp/e205/test.lock bash -c '
  echo "[lock] 획득 …"
  pkill -f GradleDaemon 2>/dev/null; sleep 2   # ← 여기서 죽는다
  ./gradlew test "$@" ; rc=$?
  …' _ "$@"
```

`pkill -f` 는 **전체 명령줄**을 패턴과 대조한다. 그런데 이 `bash -c '…'` 프로세스의 명령줄에는
스크립트 본문이 통째로 들어 있고, 그 안에 `pkill -f GradleDaemon` 이라는 **문자열이 있다.**
즉 패턴 `GradleDaemon` 이 자기를 실행 중인 부모 bash 와 매칭된다.
`pkill` 은 자기 자신은 제외하지만 **부모는 제외하지 않는다.** 부모가 SIGTERM 을 받고 죽으면서
`./gradlew test` 줄에 도달하지 못한다.

**재현 [확인]** — 실제 데몬을 건드리지 않도록 가짜 패턴으로 확인했다.
```
$ bash -c 'echo "start"; pkill -f ZZmarkerDaemonZZ 2>/dev/null; echo "survived"; exit 0' _
start
(exit 144 — survived 가 출력되지 않는다)
```

### 왜 위험한가 — 조용히 초록불이 켜진다

여덟 세션이 전부 이 스크립트를 쓴다. 그런데 **테스트가 안 돌았는데도 실패처럼 보이지 않는다.**
출력을 `| tail` 이나 `| grep` 으로 넘기면 파이프 마지막 명령의 종료코드(0)가 남아
"통과했다" 로 읽힌다. **테스트를 한 번도 안 돌린 코드가 커밋될 수 있다.**
지금까지 이 스크립트로 "테스트 통과" 를 보고한 세션이 있다면 전부 다시 봐야 한다.

### 고치는 법 — 한 줄

권고는 Gradle 이 제공하는 정식 방법이다.
```bash
./gradlew --stop 2>/dev/null || true
```
`pkill` 을 유지하려면 대괄호 트릭으로 자기 매칭을 피한다 — 정규식 `[G]radleDaemon` 은
문자열 `GradleDaemon` 에는 맞지만, 스크립트 명령줄에 있는 문자열 `[G]radleDaemon` 에는 안 맞는다.
```bash
pkill -f '[G]radleDaemon' 2>/dev/null
```

### 내 조치

**스크립트를 직접 고치지 않았다.** 관제탑이 소유한 공유 도구이고 일곱 세션이 같이 쓴다 —
내가 말없이 바꾸면 그쪽이 모르는 상태로 동작이 달라진다. **보고하고 지시를 기다린다.**

`gradlew test` 를 직접 부르지도 않았다("우회하지 마라"). 그래서 **이 MR 은 테스트 미실행 상태다.**

---

## 9. develop 재이동 대조 — S15P11E205-189 머지 · 리베이스 완료 (2026-08-02)

`origin/develop` = `9befd0f`. **리베이스했다** — 이 브랜치에는 커밋이 하나도 없어서 사실상 fast-forward 였고, untracked 파일 네 덩어리가 전부 그대로 남았다(`git status` 확인). stash 는 필요 없었다.

### 9.1 내가 의존하는 공유 파일 셋 — 전부 "더하기" 라 영향 없음

**[확인]** diff 를 직접 열어 대조했다.

| 파일 | -189 의 변경 | 나에 대한 영향 |
|---|---|---|
| `SecurityConfig` | `PUBLIC_PATHS` 에 `/api/v1/alerts`·`/api/v1/alerts/**` 두 줄 추가 | **없다.** `/api/v1/tanks/**` 는 그대로고 나는 이 배열에 줄을 넣지 않는다 → 충돌 없음 |
| `ErrorCode` | `ALERT_NOT_FOUND(A001)` 추가 | **없다.** `T001`·`T002`·`C001` 무변경, 나는 상수를 추가하지 않는다 |
| `GlobalExceptionHandler` | `NoResourceFoundException`·`NoHandlerFoundException` → 404 핸들러 추가 | **없다.** 내가 기대는 세 핸들러(`BusinessException`·`MethodArgumentNotValid`·`ServletRequestBinding`)는 무변경 |

`AlertMessageFactory` 는 시그니처가 바뀌었지만 **이 MR 은 쓰지 않는다.**

### 9.2 🔴 권한 기준을 고쳤다 — 소유자 기준이면 이 기능은 통째로 죽는다

-189 가 `TankAccessGuard` / `TankAccessRepository` 를 새로 만들면서 **어항 접근 기준을
`tank.owner_id` 가 아니라 `tank_member` 로** 잡았다. 그쪽 javadoc 이 이유를 적어 두었다 —
알림은 구성원 전체에게 가는데 소유자 기준으로 막으면 *"알림을 받은 사람이 그 알림을 못 읽는다"*.

**같은 함정이 이 MR 에도 있었다. 내 구현은 소유자 기준이었다.** 확인해 보니 더 나빴다.

**[확인]** `V2__freshwater_level_and_demo_seed.sql:65-78` — 하드웨어가 달린 `tank 1` 의
`owner_id` 는 `user 1` 이고, 그 계정은 `password_hash='N/A'` 다. 시드 주석이 직접 밝힌다 —
*"이 계정으로는 로그인 불가 … 실제 사용자가 아니다"*.

**[확인]** `OnboardingService.java:75,81` — 온보딩은 실사용자를 **자기 어항의 구성원**으로도 넣고
(`insertTankMember(myTankId, userId)`) **센서 어항의 구성원**으로도 넣는다
(`insertTankMember(sensorTankId, userId)`). **소유자로 만드는 경로는 센서 어항에 없다.**

→ 자동제어 설정이 의미를 갖는 어항은 **하드웨어가 달린 센서 어항 하나뿐**인데,
소유자 기준으로는 **실사용자 전원이 GET·PUT 모두 403** 을 받는다.
더 엄격한 정책이 아니라 **아무도 통과할 수 없는 정책**이다. 컴파일도 통과하고 자기 어항으로 짠
테스트도 통과하기 때문에, 실기기에 붙이기 전까지 아무도 모른다.

**고친 방법**: `TankAccessGuard.verifyMember` 를 주입해 쓴다. 내 리포지토리의
`findTankOwnerId` 는 지웠다 — SQL 을 복사해 두면 권한 기준이 바뀔 때 한쪽만 고쳐진다.

- 자기 어항도 그대로 통과한다. 온보딩이 소유자도 구성원으로 넣기 때문에 **구성원 기준은
  소유자 기준을 잃는 것 없이 포함한다.**
- 회귀를 막을 테스트를 추가했다 — `memberWhoIsNotOwnerCanUpdate`
  ("소유자가 아니어도 구성원이면 설정을 바꿀 수 있다"). 이게 이 MR 에서 가장 중요한 테스트다.
- 테스트 fixture 에 `tank_member` INSERT 를 넣었다. 온보딩이 실제로 하는 일과 같다.

**[결정필요-7]** 가드가 `alert` 패키지에 있어 `tanksetting → alert` 의존이 생겼다.
어항 접근 판단은 특정 도메인의 지식이 아니므로 `tank` 도메인이 생기면 그쪽으로 옮겨야 한다
(`TankLivestockRepository.findTankOwnerId` 주석이 이미 같은 계획을 적어 두었다).
지금 복사본을 만드는 것보다는 낫다고 판단했지만, 관제탑이 다르게 보면 되돌리기 쉽다.

**[미해결]** `LivestockService.verifyTankOwner` 는 여전히 소유자 기준이다. 같은 어항에 대해
"생물은 못 보는데 설정은 바꿀 수 있는" 사용자가 생긴다. 이 MR 범위 밖이라 건드리지 않았지만
**세 도메인의 권한 기준이 서로 다르다는 사실 자체가 별도로 정리되어야 한다.**

### 9.3 재검증

`./gradlew compileTestJava` → `BUILD SUCCESSFUL in 11s` (리베이스 후, 새 develop 기준).

**테스트는 여전히 못 돌렸다** — `/tmp/e205/runtest.sh` 가 아직 패치 전이다
(9행 `pkill -f GradleDaemon` 그대로, 파일 mtime 11:14 무변경). §8 참조.

---

## 10. 소유권 배정 반영 (2026-08-02)

관제탑이 공용 파일 소유권을 배정했다. **`-229` 는 `tanksetting` 패키지와 `tank_setting` 관련 전부를 갖는다.**

### 10.1 내 발자국 — 남의 소유를 고친 것은 0건

`git status` 기준 이 브랜치가 만든 것은 넷이고, **기존 파일을 수정한 것은 하나도 없다**(전부 untracked 신규).

| 경로 | 소유 |
|---|---|
| `backend/src/main/java/com/smartfishtank/tanksetting/` (6개) | **내 것** |
| `db/migration/V20260802_229__tank_setting_split_auto_control.sql` | **내 것** (`tank_setting` 관련) |
| `docs/be/S15P11E205-229-tank-setting-design.md` | **내 것** |
| `backend/src/test/java/com/smartfishtank/onboarding/TankSettingApiTest.java` | ⚠️ **배정 밖** — 아래 참조 |

**손대지 않은 남의 소유** — `MqttTopics`·`MqttClientManager`(-195), `SecurityConfig`·`ErrorCode`·`GlobalExceptionHandler`(공용), `AlertTitleResolver`·`PushType`(-230), `sensor` 패키지(-228/-232). 한 줄도 고치지 않았다.

`alert.service.TankAccessGuard` 는 **주입해서 쓰기만 하고 수정하지 않았다**(§9.2).

### 10.2 배정 밖 파일 1건 — 알림만 하고 진행한다

`TankSettingApiTest` 를 `com.smartfishtank.onboarding` 패키지에 **새로 만들었다**(기존 파일 수정 아님). MySQL 컨테이너를 하나 더 띄우지 않으려고 `OnboardingTestSupport` 를 상속해야 했고, 그 클래스가 package-private 이라 같은 패키지여야 한다(§7.3, -190 이 만든 선례와 같다). **`OnboardingTestSupport` 자체는 고치지 않았다.**

### 10.3 내 소유가 된 결정 3건을 확정한다

배정 전 관제탑에 올렸던 `결정필요` 중 셋은 전부 `tank_setting` 관련이므로 **이제 내가 정한다.** 셋 다 기존 권고대로 확정하고, 근거는 §3 의 반박에 이미 있다.

| # | 결정 | 확정 내용 |
|---|---|---|
| 1 | `auto_control_enabled` DROP 여부 | **남긴다.** ADD 만. 아직 안 머지된 형제(-194·-195·-228·-230·-231·-232)가 이 컬럼을 쓸지 알 수 없고, ADD 는 되돌릴 수 있지만 DROP 은 아니다. 머지가 끝나면 후속 티켓에서 DROP (반박 4) |
| 3 | 기본값·백필 | **전부 `FALSE`, 백필 없음.** "설정한 적 없음 = 꺼짐" 이 세 지점(컬럼 기본값·기존 행·행이 없을 때 GET)에서 같은 규칙이 되고, HW `DEFAULT_AUTO_CONTROL`("Safe first boot")과도 일치한다 (반박 5) |
| 4 | PUT 을 전체 교체로 | **네 키 필수.** 부분 허용은 `false` 와 "안 보냄" 이 구분되지 않아, 키가 빠진 요청이 켜 둔 자동제어를 조용히 끈다 (반박 2) |

**관제탑에 남는 것 둘** — 둘 다 내 소유 밖이다.
- **결정필요-6**: MySQL 컨테이너 5개 분산(§6.3). 네 클래스가 세 도메인에 흩어져 있어 합치려면 남의 파일을 고쳐야 한다.
- **결정필요-7**: `TankAccessGuard` 가 `alert` 패키지에 있다(§9.2). 옮기려면 `alert` 를 고쳐야 한다. 지금은 주입해 쓰기만 한다.
- **미해결 기록**: `LivestockService.verifyTankOwner` 는 소유자 기준이라 도메인 간 권한 기준이 어긋나 있다(§9.2). `livestock` 도 내 소유가 아니다.
