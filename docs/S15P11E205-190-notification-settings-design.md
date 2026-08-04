# S15P11E205-190 · 사용자 단위 알림 설정 — 설계서 겸 진행 보고서

> **이 파일이 세션 간 유일한 인수인계 지점이다.** 랩탑이 매일 18시 이후 꺼져서
> 화면 보고는 소실된다. 작업을 멈출 때마다 아래 세 줄을 갱신한다.

---

## 📍 세 줄 요약 (2026-08-02 00:02 기준)

| | |
|---|---|
| **한 것** | **구현·테스트 완료.** `notification`·`onboarding` 두 패키지 **176 tests · 실패 0**(실제 MySQL Testcontainers 포함). 파일 목록은 §11, 구현 중 잡은 함정은 §12. |
| **다음 할 것** | 관제탑 검토 → 지시 받으면 커밋. **커밋·푸시는 아직 하지 않았다**(지시대로). FE 에 §7 확인 요청 전달. |
| **막힌 것** | 없음. |

**브랜치** `be-feature/S15P11E205-190-notification-settings` (d0308bc = origin/develop 기준)
**상태** 설계 승인됨 · 구현 진행 중 · 커밋/푸시 금지

---

## 0. 승인 기록 (2026-08-01, 관제탑)

**설계 전체 승인.** 결론 넷 모두 동의를 받았다.

```
✓ FE 키 이름은 feeding · behavior 로 확정      mock 파일은 계약이 아니라는 판단이 맞다
✓ SENSOR_FAULT · DEVICE_OFFLINE 은 토글 없이 항상 발송
✓ 설정 행이 없는 사용자는 전부 켜진 것으로 간주하고 발송  (fail-open)
✓ 성능은 조인 한 번으로 끝낸다
✓ 마이그레이션 파일명 — 티켓 번호를 순번 자리에 (2026-08-02 관제탑이 전 세션 규칙으로 승격)
✓ 구현 순서  마이그레이션 → 엔티티/리포지토리 → 발송 필터 → 온보딩 → 테스트
```

**함께 받은 지시** — 커밋·푸시는 여전히 금지. 구현과 테스트가 끝나면 멈추고 보고.
FE 키 이름 확인 요청은 비차단이므로 기다리지 않는다.

---

## 1. 무엇을 만드는가

사용자가 알림 종류별로 푸시를 끄고 켤 수 있게 한다. **어항 단위가 아니라 사용자 단위다.**

> "알림이 시끄러워서 껐다" 는 개인 취향이지 어항의 속성이 아니다.
> 그래서 `tank_setting.alert_config` 를 건드리지 않고 `user_notification_setting` 을 새로 만든다.
> (지라 티켓 요약의 `tank_setting`·`alert_config` 표현은 낡았다 — 관제탑이 수정 예정)

세 덩어리이고 **한 브랜치에서 함께 낸다.**

```
① 설정 조회·저장 API      GET/PUT /api/v1/users/{userId}/notification-settings
② 발송 시점 필터          ★ 이번 작업의 핵심
③ 온보딩 기본행 생성      POST /users 와 같은 트랜잭션
```

### ★ ②가 핵심인 이유 — 토글은 표시 필터가 아니라 발송 필터다

FE 요청서가 두 번 강조한 지점이다. 사용자가 수온 알림을 껐으면 **발송 전에** 확인해서
보내지 않아야 한다. FE 가 받아서 숨기는 방식은 의미가 없다 — **이미 푸시 배너가 뜬 뒤**다.

```
경보 발생 → tank_member 로 대상 사용자 → 각 사용자의 설정 확인 → 켜진 사용자에게만 발송
                                          ^^^^^^^^^^^^^^^^^^^ 지금 없는 단계
```

---

## 2. 지금 코드가 어떻게 되어 있나 (조사 결과)

### 발송 경로

`AlertPipeline` → `AlertNotifier.notifyTankMembers()` → `PushTokenRepository.findFcmTokensByTankId(tankId)`

```java
// AlertNotifier.java:103 — 현재
List<String> tokens = tokenRepository.findFcmTokensByTankId(tankId);
```

```sql
-- PushTokenRepository.java:29 — 어항 구성원 전원의 토큰을 무조건 전부 가져온다
SELECT pt.fcm_token FROM push_token pt
  JOIN tank_member tm ON tm.user_id = pt.user_id
 WHERE tm.tank_id = :tankId
```

**사용자별로 거르는 단계가 없다.** 여기에 끼워 넣는 것이 이번 작업이다.

### 이미 있는 것 — 활용한다

| 자산 | 위치 | 이번 작업에서의 쓸모 |
|---|---|---|
| `PushType` enum | `notification/entity/PushType.java` | **FE 화면 축 그 자체.** 토글 7종이 이 enum 의 부분집합이다 |
| `PushType.of(type, sensorType)` | 같은 파일 | `FRESHWATER_LEVEL → WATER_LEVEL` 접기가 **이미 구현돼 있다** |
| `NotificationDeduplicator` | `notification/service/` | 억제 창. 설정 필터보다 앞에 둔다(§5) |
| Testcontainers MySQL | `PushTokenRepositoryTest` | 실제 스키마 + `ddl-auto=validate` 로 매핑 검증 |

### 시간 값 주의

`measured_at` 을 쓰지 않는다. Pico 가 한국 시각을 UTC 라벨로 보내서 **정확히 9시간 미래**다.
이 작업이 만드는 시각 컬럼은 `created_at`·`updated_at` 뿐이고 **전부 서버가 찍는다.**

---

## 3. 논점 ㉠ — FE 키 이름: `feed`·`ai` 인가 `feeding`·`behavior` 인가

### 사실관계

저장소의 `mobile/constants/notification-settings-mock.ts` 는 이렇다.

```ts
lowWaterRefill  temperature  salinity  ph  ammonia  feed  ai
                                                    ^^^^  ^^  지시받은 이름과 다름
```

**그런데 이 `id` 는 네트워크를 한 번도 타지 않는다.** `app/notification-settings.tsx` 에서
쓰이는 곳은 두 군데뿐이다.

```tsx
const [enabled, setEnabled] = useState<Record<string, boolean>>(
  Object.fromEntries(NOTIFICATION_SETTINGS.map((item) => [item.id, true])),  // 로컬 state 키
);
<View key={item.id}>                                                          // React key
```

`mobile/lib/api/` 에는 `species.ts` 와 `user.ts` 뿐 — **알림 설정 API 클라이언트가 없다.**
저장도 안 되고 화면을 나가면 토글이 초기화된다. 파일명의 `-mock` 이 정확한 표현이었다.

### 결론 — `feeding` · `behavior` 로 확정

저 문자열은 **합의된 계약이 아니라 API 가 없던 시절의 임시 라벨**이다. 맞출 대상이 아니다.

```
바꾸는 비용이 0     mock 의 id 를 고쳐도 깨질 코드가 없다.
                   반대로 서버를 feed·ai 로 맞추면 임시 라벨이 영구 계약으로 굳는다
ai 는 나쁜 이름     알림의 대상(이상 행동)이 아니라 구현 수단(AI 비전)을 가리킨다.
                   판정이 규칙 기반으로 바뀌면 키 이름이 거짓말이 된다
7/7 을 맞춘다       나머지 5개는 이미 우리 축과 같다. 5/7 만 맞추면 변환표가 남고,
                   변환표는 오타가 조용히 통과하는 자리다
```

**예외 하나** — `lowWaterRefill` 만 센서명이 아니라 액추에이터명(자동 보충)이다.
FE 가 확인해준 이름이고 화면 라벨("저수위 자동 보충 알림")과도 맞으니 그대로 둔다.

---

## 4. 논점 ㉡ — 7개 토글에 없는 알림은 어떻게 하나

### 대응표

| API 키 | `PushType` | 비고 |
|---|---|---|
| `lowWaterRefill` | `WATER_LEVEL` | 센서 **2개**가 여기로 접힌다: `WATER_LEVEL` + `FRESHWATER_LEVEL` |
| `temperature` | `TEMPERATURE` | |
| `salinity` | `SALINITY` | |
| `ph` | `PH` | |
| `ammonia` | `AMMONIA` | |
| `feeding` | `FEEDING` | `FEEDING_DONE`·`FEEDING_FAILED` 가 접힌다 |
| `behavior` | `BEHAVIOR` | **아직 발송되지 않는다** — AI 활동량이 계속 0 이라 판정 자체가 성립하지 않는다. 배선만 해두면 `-194` 가 살아나는 날 그대로 동작한다 |
| — | `SENSOR_FAULT` | **토글 없음 · 항상 발송** |
| — | `DEVICE_OFFLINE` | **토글 없음 · 항상 발송** |

`lowWaterRefill` 이 센서 2개를 덮는 것은 **공짜로 된다.** `PushType.of()` 가 이미
`FRESHWATER_LEVEL → WATER_LEVEL` 로 접고 있어서, 필터를 `PushType` 축에 걸면 자동으로 따라온다.

### 결론 — 기기 문제(`SENSOR_FAULT`·`DEVICE_OFFLINE`)는 토글 없이 항상 보낸다

관제탑 의견과 같은 결론이지만, 근거는 독립적으로 셋이다.

**① 의미가 다르다.** "수온 알림 끄기" 는 *수온이 높다고 알리지 마라* 이지
*온도계가 죽어도 알리지 마라* 가 아니다. 값이 범위를 벗어난 것과 값을 믿을 수 없는 것은
사용자가 할 행동이 다르다 — 앞은 어항을 손보고 뒤는 기기를 손본다.
`NotificationType` 이 이 둘을 이미 다른 타입으로 나눠둔 이유와 같다.

**② 실패의 무게가 비대칭이다.**

```
껐는데 보냄    가벼운 성가심. 게다가 억제 창이 60분이라 드물다
켰는데 안 보냄  사용자는 "조용하니 정상" 으로 읽는다. 실제로는 아무것도 측정되지 않는 중이다
               → 알림 체계 전체가 조용히 죽는다. 최악의 실패 모드
```

**③ FE 가 이미 그렇게 답했다.** 요청서에서 `DEVICE_OFFLINE` 억제를 30분 이상으로 올려달라고
했을 뿐 **토글 항목 추가는 불필요하다고 명시**했다(우리는 이미 60분이라 그대로 둔다).

> **검토하고 기각한 안** — "수온 토글이 꺼져 있으면 수온 센서의 `SENSOR_FAULT` 도 막자".
> 기각 이유는 ①이다. 센서 고장은 그 센서의 *값에 대한* 알림이 아니라 *기기에 대한* 알림이다.
> 토글의 의미를 사용자가 이해한 것과 다르게 확장하게 된다.

**구현상 귀결** — `PushType` 에 "이 토글로 걸러진다" 는 정보를 붙이고,
그 값이 없는 상수가 정확히 `SENSOR_FAULT`·`DEVICE_OFFLINE` 둘이다. 필터를 건너뛰는 조건이
enum 자체에서 읽힌다. 별도 예외 목록을 코드 어딘가에 두지 않는다.

---

## 5. 논점 ㉢ — 설정 행이 없는 사용자 · 성능

### 행이 없으면 전부 켜진 것으로 본다 (fail-open)

온보딩이 기본행을 만들지만 **이미 가입한 사용자는 행이 없다.** 또 온보딩을 거치지 않고
생긴 사용자(시드·수동 INSERT)도 있다.

```
없으면 보낸다    ← 채택. 알림을 못 받는 것보다 낫다
없으면 안 보낸다  ← 기각. 기존 사용자 전원이 조용히 알림을 잃는다.
                   증상이 "아무 일도 안 일어남" 이라 발견까지 오래 걸린다
```

같은 원칙을 GET 응답에도 적용한다 — 행이 없으면 **전부 `true` 를 내려준다.**
그래야 FE 가 "빈 응답" 이라는 별도 상태를 처리하지 않아도 되고, 화면에 보이는 값과
실제 발송 동작이 일치한다.

### 성능 — 조인 한 번으로 끝낸다

5초 주기로 판정이 도는 경로다. 토큰을 가져온 뒤 사용자마다 설정을 조회하면 N+1 이 난다.
**기존 토큰 조회 쿼리에 `LEFT JOIN` 을 더해 한 번으로 끝낸다.**

```sql
SELECT pt.fcm_token
  FROM push_token pt
  JOIN tank_member tm            ON tm.user_id = pt.user_id
  LEFT JOIN user_notification_setting s ON s.user_id = pt.user_id
 WHERE tm.tank_id = :tankId
   AND (s.user_id IS NULL OR <해당 토글 컬럼> = 1)
        ^^^^^^^^^^^^^^^^^ fail-open 이 이 한 조각으로 표현된다
```

`LEFT JOIN` 이라 행이 없으면 `s.*` 가 전부 `NULL` 이 되고, `NULL = 1` 은 참이 아니므로
`s.user_id IS NULL` 가드가 **반드시 필요하다.** 빼면 정확히 반대로(행 없는 사용자를 전부 차단)
동작하는데, 이건 성공 로그가 정상으로 보여서 찾기 어렵다.

**컬럼을 동적으로 끼우지 않는다.** `PushType` 을 파라미터로 받아 SQL 안에서 `CASE` 로 고른다.
문자열 조립을 하지 않으므로 주입 여지가 없고, 허용 목록이 SQL 자체에 박힌다.

`push_token(idx_token_user)` · `tank_member(idx_member_user)` 인덱스가 이미 있고,
`user_notification_setting` 은 PK 가 `user_id` 라 조인은 PK 룩업이다. 추가 인덱스가 필요 없다.

---

## 6. 설계

### 6.1 스키마

**파일명** `V20260802_190__user_notification_setting.sql`

> **`V20260802_<티켓번호>__<설명>` — 2026-08-02 관제탑이 전 세션 공통 규칙으로 정했다.**
> 여덟 세션이 동시에 도는데 서로 무엇을 썼는지 알 방법이 없어서, 날짜+순번 방식이면
> 여럿이 같은 번호를 집는다(실제로 세 세션이 제각각이었다). 티켓 번호는 세상에 하나뿐이라
> **충돌이 구조적으로 불가능하다.** `out-of-order` 가 켜져 있어 번호 순서는 무관하다.
>
> 형제들: `V20260802_189__alert_read` · `V20260802_228__sensor_reading_received_at_index`
>
> 처음에는 `V20260801_190` 으로 만들었다가 규칙 통일에 맞춰 날짜를 옮겼다.
> **어느 DB 에도 적용된 적이 없어 파일명 변경만으로 끝났다** — 로컬 `sft-mysql` 의
> `flyway_schema_history` 4개 스키마 전부에 해당 행이 없음을 확인했다.
> (테스트는 Testcontainers 라 컨테이너째 사라진다)

```sql
CREATE TABLE user_notification_setting (
  user_id          BIGINT      NOT NULL,
  low_water_refill BOOLEAN     NOT NULL DEFAULT TRUE,
  temperature      BOOLEAN     NOT NULL DEFAULT TRUE,
  salinity         BOOLEAN     NOT NULL DEFAULT TRUE,
  ph               BOOLEAN     NOT NULL DEFAULT TRUE,
  ammonia          BOOLEAN     NOT NULL DEFAULT TRUE,
  feeding          BOOLEAN     NOT NULL DEFAULT TRUE,
  behavior         BOOLEAN     NOT NULL DEFAULT TRUE,
  created_at       DATETIME(3) NOT NULL,
  updated_at       DATETIME(3) NOT NULL,
  PRIMARY KEY (user_id),
  CONSTRAINT fk_notification_setting_user
    FOREIGN KEY (user_id) REFERENCES `user`(user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
```

**`alert` 테이블은 건드리지 않는다.** 새 테이블만 만든다. 기존 사용자에 대한 백필도 하지 않는다 —
fail-open 이라 행이 없어도 정상 동작하고, 백필하면 `-189`·`-228` 과 같은 트랜잭션에서
경합할 여지만 생긴다.

**컬럼 7개 방식을 택한 이유** (행 7개짜리 key-value 방식을 기각):

```
API 계약이 고정된 불리언 7개다        한 행 ↔ 한 DTO 로 1:1 대응. 접고 펴는 로직이 없다
PUT 이 단일 UPSERT 로 끝난다          key-value 면 7행을 다뤄야 하고 부분 실패 여지가 생긴다
제품이 정한 목록이지 사용자 데이터가 아니다   확장성을 미리 살 이유가 없다 (YAGNI)
```

### 6.2 자바 구성

기존 `notification` 패키지 구조를 그대로 따른다. **새 패키지를 만들지 않는다.**

```
notification/entity/UserNotificationSetting.java          JPA 엔티티
notification/repository/UserNotificationSettingRepository.java
notification/service/NotificationSettingService.java      조회·저장·기본행 생성
notification/controller/NotificationSettingController.java
notification/dto/NotificationSettingResponse.java         JSON 표면 (7 불리언)
notification/dto/NotificationSettingUpdateRequest.java    JSON 표면 (7 불리언, 전부 필수)
```

**식별자는 전부 영어**로 쓰고 한국어는 주석과 `@DisplayName` 에만 쓴다.

DB 컬럼·자바 필드는 **서버 축(`PushType`)** 이름을 쓰고, JSON 표면 이름은
`@JsonProperty` 로 맞춘다. 그래서 §3 의 키 이름 결정이 뒤집혀도 **고칠 곳이 DTO 두 개뿐**이다.

### 6.3 발송 필터를 끼우는 지점

`AlertNotifier.notifyTankMembers()` 안, 토큰 조회 자리 하나다.

```
현재   억제 확인 → 토큰 조회(어항 전원) → 발송
변경   억제 확인 → PushType 결정 → 토큰 조회(설정 필터 포함) → 발송
                  ^^^^^^^^^^^^^^ 지금은 payload() 안에서만 계산하던 것을 위로 올린다
```

`PushType` 을 위에서 한 번 계산해 필터와 `payload()` 가 **같은 값을 공유**한다.
지금은 `payload()` 안에서만 계산하는데, 필터에서 따로 계산하면 두 곳이 어긋날 수 있다.

**분기 규칙**

```
토글이 있는 PushType     설정 필터를 건 쿼리
토글이 없는 PushType     기존 쿼리 그대로 (SENSOR_FAULT · DEVICE_OFFLINE)
PushType 이 null         기존 쿼리 그대로 — 호출자 버그이고, 이미 error 로그를 남긴다.
                        fail-open 원칙에 맞춰 막지 않는다
```

**억제 확인을 설정 필터보다 앞에 그대로 둔다.** 억제는 어항 단위라 더 싸고, 걸리면
DB 조회조차 하지 않는다. 설정 필터는 기존 쿼리에 조인 한 조각을 더한 것이라 추가 비용이 없다.

**부수 효과 하나** — 어항 구성원 전원이 그 알림을 껐으면 토큰이 0건이라 조기 반환하고,
억제 창(`markDelivered`)이 기록되지 않는다. 실제로 보낸 적이 없으니 이게 맞다.

### 6.4 API

```
GET /api/v1/users/{userId}/notification-settings
PUT /api/v1/users/{userId}/notification-settings
```

```jsonc
// 응답 · 요청 본문 공통 형태
{
  "lowWaterRefill": true, "temperature": true, "salinity": true, "ph": true,
  "ammonia": true, "feeding": true, "behavior": true
}
```

| | 동작 |
|---|---|
| **GET** | 사용자 없으면 `404 USER_NOT_FOUND`. 행 없으면 **전부 `true`** 를 내려준다(§5) |
| **PUT** | 전체 교체. 7개 전부 필수(`@NotNull`), 하나라도 빠지면 `400`. UPSERT 후 저장된 값을 응답 |

**PUT 에서 7개를 전부 필수로 받는 이유** — 부분 갱신을 허용하면 FE 가 6개만 보냈을 때
나머지 하나가 조용히 `false` 로 덮이는 사고가 난다. 전체 교체는 PUT 의 원래 의미이기도 하다.

### 6.5 온보딩 기본행

`OnboardingService.create()` 의 **같은 트랜잭션 안**에서 전부 `true` 인 행을 만든다.
`user` INSERT 뒤, 어느 위치에 넣어도 되지만 `tank_member` 등록 다음에 둔다(사용자 관련 작업끼리 모음).

```
0) speciesId 전건 검증
1) user
2) tank
3) tank_member (내 어항)
4) tank_member (센서 어항)
5) user_notification_setting   ← 추가
6) tank_setting / tank_livestock
```

**어느 계층이 쓰는가** — `OnboardingRepository`(JdbcTemplate)에 SQL 을 또 쓰지 않고
`NotificationSettingService.createDefaults(userId, now)` 를 호출한다.
이 테이블의 지식을 소유 패키지 한 곳에 모으기 위해서다. `@Transactional` 은 기본 전파(REQUIRED)라
온보딩 트랜잭션에 그대로 참여한다.

> ⚠️ 구현 시 확인할 것 — `OnboardingService` 는 현재 JdbcTemplate 만 쓴다. JPA 쓰기를 섞으면
> flush 시점이 커밋 때로 밀린다. `user` 행은 JdbcTemplate 이 즉시 INSERT 하므로 FK 는 충족되지만,
> **테스트로 실제 확인한다.** 문제가 있으면 `OnboardingRepository` 에 JdbcTemplate INSERT 를
> 두는 쪽으로 되돌린다(대안이 준비돼 있다는 뜻이지, 먼저 시도하는 쪽은 아니다).

---

## 7. FE 에 보낼 확인 요청 (비차단)

> 알림 설정 API 의 요청·응답 키를 아래 7개로 확정했습니다.
> `mobile/constants/notification-settings-mock.ts` 의 `id` 를 이 값으로 맞춰주세요 —
> 현재 `feed`·`ai` 두 개만 다릅니다.
>
> `lowWaterRefill` `temperature` `salinity` `ph` `ammonia` `feeding` `behavior`
>
> 참고로 **센서 고장·기기 연결 끊김은 토글 대상이 아니라 항상 발송**됩니다.
> (요청서에서 토글 항목 추가가 불필요하다고 하신 내용과 같습니다)

FE 가 API 클라이언트를 붙이기 전까지만 답이 오면 된다. 백엔드 작업은 막히지 않는다.

---

## 8. 테스트 계획

| 대상 | 확인할 것 |
|---|---|
| 리포지토리 (Testcontainers) | 토글 끈 사용자의 토큰이 빠진다 · **설정 행이 없는 사용자는 포함된다** · `PushType` 별로 올바른 컬럼을 본다 |
| `AlertNotifier` | 토글이 꺼져 있으면 `FcmSender` 가 호출되지 않는다 · `SENSOR_FAULT`·`DEVICE_OFFLINE` 은 설정과 무관하게 발송 · `FRESHWATER_LEVEL` 경보가 `lowWaterRefill` 토글을 따른다 |
| 서비스/컨트롤러 | GET 행 없을 때 전부 `true` · GET 없는 사용자 404 · PUT UPSERT 후 값 반영 · PUT 필드 누락 시 400 |
| 온보딩 | `create()` 후 행이 존재하고 7개가 전부 `true` · 롤백 시 같이 사라진다 |
| 엔티티 매핑 | `ddl-auto=validate` 로 컨텍스트가 뜨는 것 자체 (기존 `PushTokenRepositoryTest` 관용구) |

⚠️ **`AlertNotifier` 는 대상이 없으면 debug 로그만 남기고 정상 종료한다 — 예외가 안 난다.**
그래서 "발송되지 않았다" 를 확인할 때 반드시 `FcmSender` 호출 여부로 검증한다.
예외가 안 났다는 것만으로는 아무것도 증명되지 않는다.

---

## 9. 지켜야 할 제약 (관제탑 지시)

```
✕ alert 테이블에 컬럼 추가        새 테이블만 만든다
✕ tank_setting 수정               사용자 단위로 결정됐다
✕ 브랜치 이름 변경
✕ 커밋 · 푸시                     승인 뒤에 코드, 커밋은 별도 지시
✕ measured_at 사용                Pico 시계가 +9시간. 서버가 찍는 값만 쓴다
✕ Co-Authored-By Claude 트레일러
✓ 커밋 메시지 형식                [be-feature] 요약 (S15P11E205-190)
✓ 식별자는 영어                   한국어는 주석과 @DisplayName 에만
✓ 마이그레이션 파일명 충돌 회피    -189(alert_read) · -228(sensor_reading 인덱스) · V20260801_1
```

---

## 10. 변경 이력

| 시각 | 내용 |
|---|---|
| 2026-08-01 19:40 | 최초 작성. 조사 완료, 논점 4개 결론, 설계 확정. **승인 대기** |
| 2026-08-01 19:50 | 관제탑 승인 기록(§0). 구현 착수 |
| 2026-08-02 00:02 | **구현·테스트 완료**(§11 · §12). 176 tests 실패 0. 커밋 안 함 |

---

## 11. 만든 것 · 고친 것

### 새 파일 (8)

```
backend/src/main/resources/db/migration/
  V20260802_190__user_notification_setting.sql

backend/src/main/java/com/smartfishtank/notification/
  entity/UserNotificationSetting.java
  repository/UserNotificationSettingRepository.java
  service/NotificationSettingService.java
  controller/NotificationSettingController.java
  dto/NotificationSettingResponse.java
  dto/NotificationSettingUpdateRequest.java

backend/src/test/java/com/smartfishtank/
  notification/service/AlertNotifierSettingFilterTest.java        발송 필터 분기 (16)
  notification/repository/UserNotificationSettingRepositoryTest.java  SQL 필터 (6)
  onboarding/NotificationSettingApiTest.java                      API·온보딩 (8)
```

### 고친 파일 (4)

| 파일 | 무엇을 |
|---|---|
| `notification/entity/PushType.java` | `userConfigurable()` 추가 — 기기 문제 둘만 `false` |
| `notification/repository/PushTokenRepository.java` | `findFcmTokensByTankIdAndPushType` 추가 (LEFT JOIN 한 번) |
| `notification/service/AlertNotifier.java` | `PushType` 계산을 위로 올리고 `findTargetTokens` 분기 삽입 |
| `onboarding/OnboardingService.java` | 같은 트랜잭션에서 `createDefaults(userId)` 호출 |
| `notification/service/AlertNotifierTest.java` | 기존 스텁 보정 (§12 ②) |

`SecurityConfig` 는 **고치지 않았다** — `PUBLIC_PATHS` 에 `/api/v1/users/**` 가 이미 있다.

### 테스트 결과

```
notification · onboarding 두 패키지    176 tests · 실패 0 · 건너뜀 0
그중 실제 MySQL(Testcontainers)         UserNotificationSettingRepositoryTest
                                       NotificationSettingApiTest
                                       PushTokenRepositoryTest · Onboarding* 4종
```

---

## 12. 구현 중 잡은 함정 (설계 때 몰랐던 것)

### ① `SELECT EXISTS` 는 `boolean` 으로 못 받는다 — 500 이 났다

```java
// ✕ ClassCastException: Long cannot be cast to Boolean
@Query(value = "SELECT EXISTS (SELECT 1 FROM `user` WHERE user_id = :userId)", nativeQuery = true)
boolean existsUserById(Long userId);

// ✓ COUNT 로 받아서 자바에서 판정한다
@Query(value = "SELECT COUNT(*) FROM `user` WHERE user_id = :userId", nativeQuery = true)
long countUserById(Long userId);
```

MySQL 의 `EXISTS`·`COUNT` 는 둘 다 `BIGINT` 를 돌려주고 **네이티브 쿼리는 스프링이 타입을
바꿔주지 않는다.** API 7개 중 6개가 이것 하나로 500 이었다.
`user_id` 가 PK 라 `COUNT` 여도 인덱스 룩업 한 번이다.

### ② 기존 `AlertNotifierTest` 가 통째로 깨질 뻔했다

수온 같은 "끌 수 있는 종류" 가 새 쿼리로 가는데, 기존 테스트는 **옛 메서드에만 스텁**이
걸려 있었다. 목이 빈 리스트를 돌려주고 → 발송이 없고 → 억제·payload 검증이 전부 실패한다.
`토큰이(...)` 헬퍼로 두 경로를 함께 스텁하게 바꿨다. 기존 테스트의 의도(분기 뒤의 흐름)는
그대로 두고, 분기 자체는 새 테스트가 본다.

**이건 설계 단계에서 예측했어야 했다** — 조회 메서드를 갈아끼우면 그걸 스텁한 테스트가 전부
영향을 받는다. 다음에 비슷한 교체를 할 때는 호출부뿐 아니라 **스텁 지점도 먼저 세어본다.**

### ③ JdbcTemplate + JPA 혼용은 문제없었다

설계에서 "확인 필요" 로 남겼던 항목이다. `OnboardingService`(JdbcTemplate)가 `user` 를
즉시 INSERT 하고 `NotificationSettingService`(JPA)가 커밋 직전에 flush 해도
FK 가 충족된다. `NotificationSettingApiTest` 의 온보딩 두 테스트가 이걸 확인한다
(롤백 테스트 포함 — 어종이 없으면 설정 행도 남지 않는다).
**대안(JdbcTemplate 으로 되돌리기)은 쓰지 않았다.**
