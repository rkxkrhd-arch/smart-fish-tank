# S15P11E205-228 · [be] 그래프 조회 API — 24시간 요약 통계 + 커서 히스토리

> **브랜치** `be-feature/S15P11E205-228-graph-query` (이름 변경 금지)
> **부모** S15P11E205-66 백엔드 공통 기반 · 플랫폼
> **워크트리** `/home/ssafy/orca/workspaces/S15P11E205/graph-query-228`

---

## 🔺 세 줄 요약 (작업 멈출 때마다 갱신 · 2026-08-02 11:45 KST)

1. **한 것** — 설계·검증 완료(B·C·G·H 승인). **구현 1~4단계 완료** — `V20260802_228` 인덱스(DDL 실측) · `GraphMetric`/`GraphInterval`/DTO 4개 · 롤업 적재 4개(**upsert SQL 실측 검증 §6.1**) · **`Aggregate` + 조회 리포지토리**. `compileJava` 성공. develop 5커밋 뒤처짐, **충돌 위험 0 확인(§6.2)**.
2. **다음 할 것** — **§7의 5~7단계** — 그래프 서비스(닫힌=롤업/진행중=원본, DAY는 KST 가중평균, 암모니아는 MAX) · 커서 페이징 · 암모니아 상승 엣지. 그다음 8단계 테스트.
3. **막힌 것** — 없음. 🔓 **테스트 락 해제**됨 — 이제 `/tmp/e205/runtest.sh` 로 각자 실행(§1.6). 아직 테스트를 안 짜서 돌릴 것이 없다. 미결 **I**(`lastReceivedAt`) 판단 대기 · **신규 결정필요 K**(§3.3.1 요약 창 3분할) · 리베이스는 커밋 후 지시 대기.

---

## 1. 확정된 지시 (관제탑, 재논의 금지)

### 1.1 기능 전제

| # | 내용 |
|---|---|
| 1 | 요약 통계는 화면 토글과 **무관하게 항상 현재 시각 기준 24시간**. 최고·평균·최저 3값. 토글 바꿔도 안 변함 |
| 2 | 암모니아는 단계라 최고/평균/최저가 성립 안 함 → **최고 단계 + 정상 이탈 횟수** 2개만 |
| 3 | 그래프 본문은 **10칸 단위**. 시간 토글이면 10시간, 일 토글이면 10일. 왼쪽 스와이프로 이전 10칸 → **커서 기반 페이징** |
| 4 | 롤업은 **`sensor_reading_1h` 하나만** 사용. 분·일 롤업 테이블은 만들지 않음 |
| 5 | 일 단위 그래프는 1h 롤업을 재집계. 평균은 **가중평균** `SUM(avg×count)/SUM(count)`. 단순평균 금지 |
| 6 | **닫힌 버킷은 롤업에서, 진행 중 버킷은 `sensor_reading` 원본에서** 계산 |

### 1.2 제약

| # | 내용 |
|---|---|
| 1 | **`alert` 테이블 절대 건드리지 말 것.** S15P11E205-186 알림 엔진이 ALTER 중. 다른 테이블은 무관 |
| 2 | Flyway `out-of-order` ON → 번호 순서 무관. 단 **새 마이그레이션이 정말 필요한지 먼저 따질 것** |
| 3 | **시간축은 `received_at`.** `measured_at` 시간 조건 조회 금지 (§2.1) |
| 4 | 커밋 메시지 `[be-feature] 요약 (S15P11E205-228)`. **Co-Authored-By Claude 절대 금지** |
| 5 | 식별자는 전부 영어. 한국어는 주석과 `@DisplayName` 에만 |
| 6 | **커밋·푸시 금지.** 허락 전까지 작업 트리에만 둘 것 |

### 1.3 진행 방식

- 1단계 설계 → 2단계 설계 검증 → **보고 후 정지**. 승인 뒤 구현.
- 설계 검증은 **다른 관점에서 반박을 시도하는 단계**. 문제를 못 찾으면 검증을 안 한 것.
- 보고서에 **확인 / 추정 / 결정필요** 표기. **파일·행 번호를 직접 열어 대조했거나 DB를 직접 조회한 것만 "확인"**. 짐작은 전부 "추정".

### 1.4 운영 규율 (2026-08-01 신설)

- 랩탑이 **매일 18시 이후 보관함에서 전원 차단**. 세션이 저녁마다 죽고 다음 날 재개.
- 유의미한 상태는 **전부 이 파일에 수시 갱신**. 화면 보고만으로 남기지 말 것.
- **멈출 때마다 맨 위 세 줄 요약 갱신** (한 것 / 다음 할 것 / 막힌 것).
- 18시가 가까우면 **오래 걸리는 빌드·테스트를 새로 시작하지 말 것**.
- 커밋·푸시 금지는 유지. 파일은 커밋 없이도 디스크에 남음.

### 1.5 마이그레이션 파일명 규칙 (2026-08-02 관제탑 통일)

여덟 세션이 동시에 도는 상황에서 **순번 방식(`_1`·`_2`·`_190`)은 반드시 충돌한다.** 서로 무엇을 썼는지 알 방법이 없기 때문이다.

```
V20260802_<티켓번호>__<설명>.sql
```

티켓 번호는 세상에 하나뿐이라 절대 겹치지 않는다. 예 — 189 → `V20260802_189__alert_read` · 190 → `V20260802_190__user_notification_setting` · **228 → `V20260802_228__sensor_reading_received_at_index`**.

> ✅ **이 티켓 조치 완료** — `V20260801_2__…` → `V20260802_228__…` 로 개명. **DB 적용 이력이 없어**(`flyway_schema_history` 조회로 확인) 이름만 바꾸면 끝이었고 이력 삭제는 불필요했다. 설계서 내 참조 5곳도 같이 고쳤다.

### 1.6 메모리·빌드 규율 (2026-08-02 관제탑 공지)

랩탑 총 메모리가 5.8GB 인데 여덟 세션 + MySQL·Redis·MQTT 컨테이너 + Gradle 데몬이 함께 돈다. **여유가 1.5GB 안팎이다.**

| # | 규칙 |
|---|---|
| 1 | **`gradlew test`·`bootRun` 은 돌리기 전에 반드시 관제탑에 먼저 알린다.** 다른 세션과 순서를 잡아 준다 |
| 2 | 컴파일만 볼 거면 **`compileJava`·`compileTestJava`** — 컨테이너를 안 띄운다 |
| 3 | 부분 테스트는 **`test --tests <클래스>`** 로 좁힌다. **전체 테스트는 마지막 한 번만** |
| 4 | 로컬 MQTT 브로커는 1883 하나를 전 세션이 공유한다. 발행 테스트는 다른 세션이 본다(-195·-231·-232 주의) |

**실측 【확인】**
- `free -m` → total **5,922MB** · available **1,464MB** (공지의 1.8GB보다 더 빠듯하다)
- 살아 있는 Gradle 데몬은 **1개, 758MB** (공지는 2개였으므로 하나는 이미 죽은 듯)
- **이 레포 테스트는 Testcontainers(MySQL)를 실제로 쓴다** — `build.gradle:77-79`, `OnboardingTestSupport`·`PushTokenRepositoryTest`·`OnboardingSensorTankFallbackTest`. 즉 `gradlew test` 는 확실히 컨테이너를 띄운다

#### 🔒 테스트 실행 — 자동 직렬화 (2026-08-02 오후 · 수동 순번제 폐지)

수동 순번제가 병목이라 **파일 락 기반 자동 직렬화**로 바뀌었다. 이제 신호를 기다릴 필요 없이 각자 돌리면 된다.

```bash
cd <워크트리>/backend
/tmp/e205/runtest.sh                    # 전체
/tmp/e205/runtest.sh --tests <클래스>    # 범위 지정
```

- **🚫 `./gradlew test` 를 직접 부르지 마라.** 락을 우회하면 두 세션이 동시에 Testcontainers 를 띄워 **WSL 전체가 멎고 여덟 세션이 다 죽는다.** 2026-08-01 밤에 실제로 발생했다.
- **커밋 직전에는 반드시 인자 없이 전체로 한 번** 돌린다.
- 스크립트 실측 동작 【확인】 — `flock -w 3600 /tmp/e205/test.lock` 으로 대기(상한 1시간) → 락 획득 후 `pkill -f GradleDaemon` 으로 메모리 확보 → `./gradlew test "$@"` → 종료코드 그대로 반환.

> ✅ 앞서 적어 둔 "`./gradlew --stop` 을 개별 세션이 쓰면 안 된다" 는 경고는 **이 스크립트가 해결했다.** 데몬 정리가 락 안에서 일어나므로 다른 세션의 테스트와 겹치지 않는다.
>
> 🟡 다만 **`compileJava` 는 락을 타지 않는다.** 다른 세션이 컴파일 중일 때 누군가 `runtest.sh` 를 잡으면 그 컴파일 데몬이 같이 죽어 `Gradle build daemon disappeared unexpectedly` 로 실패할 수 있다. 재실행하면 되지만, 컴파일이 갑자기 깨지면 원인은 대개 이것이다.

> ⚠️ **`./gradlew --stop` 을 함부로 쓰지 마라.** 여덟 워크트리가 같은 `~/.gradle` 을 공유하므로 그 데몬은 **다른 세션 것일 수도 있다.** 758MB 를 회수하고 싶으면 관제탑이 전체를 조율해야 한다 — 개별 세션이 독단으로 죽이면 남의 빌드가 중간에 깨진다.

#### 이 티켓의 대응 — 테스트를 컨테이너 없이 짠다

메모리 제약은 설계로 흡수한다. **판정·계산 로직을 순수 함수로 빼면 Testcontainers 가 필요 없다.**

| 테스트 대상 | 필요한 것 |
|---|---|
| KST 자정 절삭(`GraphInterval.truncate`) | **순수 JUnit** — 컨테이너 0 |
| 가중평균 재집계 | **순수 JUnit** |
| 암모니아 상승 엣지 카운팅 | **순수 JUnit** |
| 커서 시간 격자 계산 | **순수 JUnit** |
| 빈 데이터 → null 통계 매핑 | **순수 JUnit** |
| 리포지토리 네이티브 쿼리 | DB 필요 → **마지막 한 번에 몰아서** |

→ **§7-8 테스트는 순수 단위 테스트부터 짜고, DB 가 필요한 것만 따로 모아 관제탑에 알린 뒤 한 번에 돌린다.**

---

### 1.8 공용 파일 소유권 (2026-08-02 관제탑 배정)

승인 병목을 없애려고 파일 소유자를 정했다. **내 소유는 자유롭게 고치고, 남의 소유는 손대지 않는다. 배정에 없는 파일은 한 문장으로 알리되 멈추지 않고 진행한다.**

| 티켓 | 소유 |
|---|---|
| **-228 (나)** | **`graph` 패키지 전체 · `sensor` 패키지의 조회 계열** |
| -195 급여 | `mqtt` 패키지 전체 · feeder 관련 |
| -229 어항설정 | `tanksetting` 패키지 · `tank_setting` 관련 |
| -230 오프라인 | `device` 패키지 · **`common/scheduling`** · `AlertTitleResolver` · `PushType` · `NotificationType` · alert 도메인 `Alert` |
| -231 액추에이터 | actuator 관련 전부 |
| -232 염분 | **`sensor` 의 `TelemetryService`·`TelemetryMapper`** · 염분 산출 관련 |

**내 것 (조회 계열)** — `SensorQueryController` · `SensorQueryService` · `SensorReadingRepository` · `Period` · `SensorHistoryResponse` · `SensorLatestResponse` · `projection/*`
**내 것 아님** — `TelemetryService` · `TelemetryMapper` (-232). 시간축 근거로 **인용만** 하고 고치지 않는다.

#### ✅ 미결 F 해소 — 틀린 주석을 내가 고칠 수 있다

§2.4 에서 반증한 "JDBC 가 +9시간 시프트한다" 주석은 `SensorReadingRepository.java:53-59` 와 `SensorQueryService.java:25-27` 에 있다. **둘 다 조회 계열 = 내 소유**다. 승인 없이 고친다.

> ⏳ **단, 리베이스 후에 한다.** 지금 고치면 tracked 파일이 수정돼 작업 트리가 더러워지고 리베이스 절차가 복잡해진다. 기능에 영향이 없는 주석 교정이라 급하지 않다.

#### 📌 관제탑에 알리는 것 (승인 대기 없이 진행)

1. **`application.yml` 은 배정에 없다.** 리베이스 후 `sensor:` 블록에 `rollup:` 하위 4줄을 추가한다(§6.2). 186 이 고친 `fcm:` 블록과 다른 구역이라 충돌 여지는 작다.
2. **`@EnableScheduling` 이 겹칠 수 있다.** 내가 `graph/config/GraphSchedulingConfig` 에 두었는데(내 패키지), **-230 이 `common/scheduling` 을 소유**하므로 거기에도 붙일 공산이 크다. **중복 적용은 무해하다**(스프링이 idempotent). 다만 나중에 한쪽으로 합치는 게 깔끔하다 — 합친다면 공용인 `common/scheduling` 쪽이 맞고, 그때 내 클래스를 지우면 된다.

#### 🟡 -232 가 `SensorType` 에 SALINITY 를 추가할 가능성

염분을 다루려면 `sensor/entity/SensorType` 에 `SALINITY` 를 넣어야 한다(현재 없음). 그 enum 은 조회·수집 양쪽이 쓰는 공용이다.

**내 설계는 그 변경에 안전하다.** `GraphMetric` 을 `SensorType` 과 **분리된 별도 enum** 으로 만들었기 때문에, `SensorType` 에 값이 늘어도 **그래프 지표가 조용히 늘지 않는다.** `?metric=SALINITY` 는 계속 400 이고, 그게 맞다 — FE 에 염분 탭이 없다. (`SensorType` 을 그대로 파라미터로 썼다면 여기서 계약이 어긋났을 것이다.)

### 1.7 임계값 정본 = 백엔드 (2026-08-02 관제탑 공지)

FE 임계값 논쟁 결론 — **FE가 백엔드 기준을 따른다.** 도감 기반 임계값이 정본이고 앱이 자기 코드를 그 숫자에 맞춘다. **우리는 아무것도 바꾸지 않는다.**

- 정상 구간 = 어항에 든 어종들의 **도감 범위 교집합**
- 주의 구간 = 그 바깥 **여유폭 이내** — 수온 ±1.0℃, pH ±0.3
- `SpeciesThresholdResolver` 가 `tank_livestock` ⋈ `marine_species` 로 계산하는 그대로 유지

근거 — **HW 펌웨어 상수 3개가 이 규칙에서 그대로 재현된다.** 급여잠금 27.0 = 도감 상한 26.0 + 여유폭 1.0 · 급여해제 26.0 = 도감 상한 그대로 · 에어펌프 가동 7.9 = 도감 pH 하한 그대로. FE 표를 따랐으면 앱·서버는 맞고 **HW만 어긋나는** 상태가 됐을 것이다.

#### 이 티켓(-228)에 미치는 영향 — **없음** 【확인】

| 확인 항목 | 결과 |
|---|---|
| 설계서에 `threshold`·`임계`·`도감`·`marine_species`·`tank_livestock`·`SpeciesThreshold` 언급 | **0건** (grep) |
| 내 워크트리에 `alert/` 패키지 | **없음** (2026-08-02 오전 기준) |

> ⚠️ **2026-08-02 오후 갱신** — `alert/` 패키지가 **develop 에 들어왔다**(§6.2). `SpeciesThresholdResolver`·`SensorJudge`·`AlertPipeline`·`ThresholdBand` 가 이제 develop 에 있다. 위 표의 "develop 미반영" 은 더 이상 사실이 아니다.
> **결론은 안 바뀐다** — 내 코드가 그것들을 안 쓴다는 사실은 그대로다. 다만 "향후 결합 가능성"(아래)이 **기술적으로 가능해졌다.**

**구조적 이유** — 이 API는 **판정을 하지 않는다.** 요약은 `max/avg/min` 원시 집계고 히스토리는 버킷 집계다. 임계값이 개입할 자리가 없다.

유일한 판정성 항목인 **암모니아 이탈 횟수도 임계값과 무관하다.** `AmmoniaLevel` 은 HW가 색으로 판정한 고정 등급이고, `AmmoniaLevel.java:51-53` 이 *"암모니아 독성은 어종과 무관하다 … 이것만은 고정이다"* 라고 못박았다. 어종 도감이 개입하지 않는다.

**→ 되돌릴 것 없음.**

#### 파생 주의 — 레벨 값 도메인은 영어 enum 이름으로 고정한다

FE mock 은 암모니아 단계를 **한국어**로 들고 있다 — `Nh3Level = "정상" | "주의" | "경고" | "위험"`(`graph-mock.ts:20`). 응답에는 **`SAFE`·`ALERT`·`ALARM`·`TOXIC`(영어 enum 이름)** 을 담고 한국어 라벨 매핑은 FE가 한다. 제약 5(식별자는 전부 영어)이자, 방금 논쟁이 난 "FE 표기와 BE 표기가 갈라지는" 문제를 원천 차단하는 선택이다.

#### 향후 결합 가능성 (지금은 범위 밖)

임계값 정본이 BE로 확정됐으므로, FE가 곧 **그래프에 "정상 범위 밴드"를 그리려고 임계값을 요청**할 수 있다. 지라 본문에도 FE mock(`TrendLineChart` 는 points+unit 만 받음)에도 밴드는 없으므로 **이번 범위가 아니다.** 필요해지면 별도 티켓으로 받는다 — `SpeciesThresholdResolver` 가 develop 에 들어온 뒤에야 가능하다.

---

## 2. 실측 결과

### 2.1 시간축 = `received_at` 【확정】

**근거 (HW 담당자 라이브 측정, 관제탑 공유)** — Pico가 한국 시각을 재고 그것을 UTC인 것처럼 라벨링해 전송. 오차 정확히 9시간, `clockSkewSeconds` **32399 · 32398** 두 번 실측.

`measured_at` 으로 최근 24시간을 조회하면 실제 잡히는 구간은 **33시간 전 ~ 9시간 전**. 최근 9시간이 통째로 비어 그래프가 9시간 전에서 멈춘다.

`received_at` 이 믿을 수 있는 이유 — 서버가 직접 찍는다. **`TelemetryService.java:79`** 의 `LocalDateTime.now(ZoneOffset.UTC)`. 기기 시계와 무관. 【확인】

**부수 효과** — `received_at` 기준이면 지각 데이터가 원리적으로 없다(수신 순간에 찍는 값). 닫힌 버킷은 진짜로 닫힌다 → 롤업 배치 설계가 단순해진다.

#### `measured_at` 보정 저장 = 기각 【확인 · SHOW CREATE TABLE 대조】

```sql
PRIMARY KEY (id, measured_at)
UNIQUE KEY uq_reading (tank_id, sensor_type, measured_at)
PARTITION BY RANGE COLUMNS(measured_at)
```

- 보정 전 행과 보정 후 행이 섞이면 **`uq_reading` 중복 방지가 무너진다.** MQTT QoS 1이라 재전송이 실제로 온다.
- `measured_at` 은 PK이자 파티션 키라 **기존 데이터 백필이 사실상 불가능**(파티션 재배치 동반).
- **기존 데이터는 `measured_at` 이 어긋난 채로 두되, `received_at` 은 정상이므로 과거 데이터도 그대로 쓸 수 있다.**

#### ⚠️ 철회된 근거 (기록용)

초기 보고에서 "스큐가 +9h가 아니라 +7h18m이고 상수가 아니다"라고 했으나 **철회**. 그 36행은 라이브 데이터가 아니라 **리플레이 배치**였다. 【확인】

```
distinct measured_at 12개 · measured_at 구간 55초 (정확히 5초 간격)
distinct received_at 12개 · received_at 구간 1.765초   ← 12사이클이 1.8초에 몰림
```

5초 주기 장비라면 수신도 55초에 걸쳐야 한다. 스크립트가 하드코딩 타임스탬프를 한 번에 쏜 것. **그 데이터로는 기기 스큐를 잴 수 없다.** 결론은 안 바뀌고 근거만 교체.

### 2.2 롤업은 완전히 비어 있고 채우는 코드가 없다 【확인】

| 근거 | 결과 |
|---|---|
| `grep -rn "sensor_reading_1h\|rollup\|@Scheduled"` 전체 레포(build 제외) | 히트는 **DDL·주석·문서뿐**. 쓰기 코드 **0건** |
| `@Scheduled` / `@EnableScheduling` 자바 소스 | **0건** (`tech-stack-decision.md:35` 에 계획으로만 존재) |
| `SELECT COUNT(*)` | `_1m` **0행** · `_1h` **0행** · `_1d` **0행** |

지라 본문도 동일 — *"롤업 테이블은 현재 아무도 쓰지 않고 배치도 없다."*

**→ `bucket_start` 축이 아직 안 정해져 있으므로 지금 정하면 오염 없이 시작할 수 있다.**
**→ `bucket_start` 는 `received_at` 기준으로 만든다.** `measured_at` 기준이면 롤업이 9시간 밀려 원본과 영원히 어긋난다. 【확정】
**→ 적재 코드가 이번 티켓에 반드시 포함돼야 한다.** 안 넣으면 그래프는 100% 빈 배열.

### 2.3 파티션 프루닝 조건 【확인 · EXPLAIN 실측】

`received_at` 에는 인덱스가 없고 파티션 키는 `measured_at` 이다. 【확인】

```sql
PRIMARY KEY (id, measured_at)
UNIQUE KEY uq_reading (tank_id, sensor_type, measured_at)
-- received_at 인덱스 없음
```

**해법 — 조건을 둘 다 건다.** `received_at BETWEEN from AND to` 로 정확히 거르고, 동시에 `measured_at >= 하한` 을 느슨하게 걸어 프루닝을 살린다. **상한은 걸지 않는다**(미래로 밀려 있으므로).

EXPLAIN 실측:

| 조건 | partitions | type | key_len |
|---|---|---|---|
| `received_at` 단독 | p2026_07, 08, 09, pmax (전부) | `ref` | 9 |
| `+ measured_at >= from` | 동일\* | **`range`** | **16** |
| `+ measured_at >= '2026-09-20'` | **p2026_09, pmax** (2개 제거) | `range` | 16 |

\* 첫 두 행이 4파티션인 건 프루닝 실패가 아니라 `from=2026-07-31` 이 첫 파티션 내부라 잘라낼 게 없어서다.

**기대 이상의 이득** — 프루닝뿐 아니라 `uq_reading` 인덱스가 `ref`→`range` 로 좁혀진다(key_len 9→16). `ref` 는 그 어항·센서의 전체 기간을 훑고, `range` 는 시간 구간만 본다.

#### 🔴 여유폭이 필요하다 (검증에서 발견)

지시문의 근거는 *"`measured_at` 은 `received_at` 보다 항상 크거나 같다"* 인데 **시계가 고장난 지금만 참이다.**

시계가 정상화되면 `measured_at = received_at − 전송지연` 이 되어 부등호가 뒤집힌다. `received_at` 이 `from` 바로 위인 **경계 행의 `measured_at` 이 `from` 아래로 떨어져 조용히 탈락**한다. 로그에 아무것도 안 남는다.

지연이 초 단위면 무시할 만하지만 **MQTT QoS 1 재전송**이 실제로 온다. 브로커가 재연결 후 백로그를 쏟으면 `received_at − measured_at` 이 분~시간 단위가 된다.

```
measured_at >= :from   →   measured_at >= :fromMinusMargin   (margin = 1일)
```

파티션이 **월 단위**라 1일 여유는 프루닝을 거의 훼손하지 않는다. `from` 을 하루 당겨 재측정한 결과 **`p2026_09, pmax` 로 동일 — 추가 비용 0**. 【확인】

값은 자바에서 `from.minusDays(1)` 로 계산해 바인딩한다 (`SensorReadingRepository.java:53` 의 "SQL에 `INTERVAL` 쓰지 마라" 규칙 준수).

> **미결** — 이 여유폭 1일에 대한 관제탑 승인 대기.

### 2.4 "JDBC가 +9시간 시프트한다"는 기존 주석은 사실이 아니다 【확인】

`SensorReadingRepository.java:53-59` 와 `SensorQueryService.java:25-27` 이 주장하는 내용인데 반증된다.

| 근거 | 값 |
|---|---|
| `flyway_schema_history.installed_on` = **DB측 `DEFAULT CURRENT_TIMESTAMP`** (SHOW CREATE 확인) → V1 적용 시각 | `2026-07-30 06:38:21` |
| `sensor_reading.received_at` 최댓값 (= 자바가 계산한 UTC) | `2026-07-30 07:11:57` |
| MySQL 세션·글로벌 타임존 | `+00:00` (`docker-compose.yml:21` `--default-time-zone=+00:00`) |

드라이버가 +9h를 더해 저장한다면 자바가 실제 계산한 UTC는 `2026-07-29 22:11` 이 되어, **테이블이 생기기 8시간 27분 전에 INSERT된 셈이라 모순**이다. 따라서 `LocalDateTime` 은 변환 없이 저장되고 MySQL `NOW()` 와 같은 축이다.

> ⚠️ **기기 스큐 +9h(§2.1)와 JDBC 시프트 +9h는 서로 다른 주장이다.** 전자는 참, 후자는 거짓. 혼동 금지.
> 실무 함의 — 바인딩 파라미터 방식은 그대로 써도 맞게 동작하지만 근거 주석이 틀렸다. `clock-skew-tolerance-hours: 12` 상한 패치는 `received_at` 기준에서 **불필요**해진다.

### 2.5 센서 데이터 현황 — 🔴 지금 배포하면 4개 탭 전부 빈 화면

**운영 서버 (관제탑 실측)**

```
마지막 수신 2026-07-31 07:11 UTC · 26시간 넘게 끊김 · ageSeconds > 96,000 · stale=true
들어오는 센서: TEMPERATURE · WATER_LEVEL · FRESHWATER_LEVEL   (3종뿐)
데이터 없음:   PH · AMMONIA · SALINITY                         (0행)
```

**로컬 DB (직접 조회, 독립 확인)** — 운영 수치는 검증 못 했으나 **센서 구성이 정확히 일치**. 【확인】

```
TEMPERATURE / WATER_LEVEL / FRESHWATER_LEVEL  각 12행
PH · AMMONIA · SALINITY                        0행
마지막 수신 2026-07-30 07:11:58 UTC (age 183,170초 ≈ 50.9시간)
vision_result                                  0행
alert                                          0행
```

운영은 하루 뒤 배치로 보이고, 같은 테스트 패턴이 두 DB에 각각 한 번씩 들어간 것으로 읽힌다. 【추정】

#### 수온마저 빈 그래프다

```
지금(UTC)         2026-08-01 10:04
24시간 창 하한     2026-07-31 10:04
운영 마지막 수신   2026-07-31 07:11    ← 창 하한보다 약 3시간 이르다
```

**24시간 요약은 수온까지 포함해 전부 null.** 히스토리 첫 페이지도 비고, 왼쪽으로 두세 번 스와이프해야 데이터가 나온다.

**활동량은 `vision_result` 0행이라 원래부터 비어 있다.** → **수온·pH·암모니아·활동량 4개 탭 전부 빈 화면.**

**API 버그가 아니라 데이터 문제이며 코드로 고칠 수 없다.** 미결 B가 "있으면 좋은 것"에서 **시연 차단 요인**으로 격상.

### 2.6 기타 확인 사항 【확인】

- **`alert` 0행 + `-186` ALTER 중** → 암모니아 이탈 횟수의 소스로 쓸 수 없다. 원본에서 세야 한다.
- **롤업 테이블 `sensor_type` ENUM 에 `ACTIVITY` 값이 없다** → 활동량은 구조적으로 `sensor_reading_1h` 에 못 들어간다.
- **`SensorType.java:4`** = `TEMPERATURE, PH, AMMONIA, WATER_LEVEL, FRESHWATER_LEVEL`. **SALINITY가 자바 enum에 없다**(DB ENUM에만 존재).
- **`GlobalExceptionHandler.java:63-73`** 이 `MethodArgumentTypeMismatchException` 을 `INVALID_INPUT_VALUE`(C001, **400**)로 처리. 잘못된 metric 값은 이미 400 → 새로 만들 필요 없음.
- **`ErrorCode.java:21`** `TANK_NOT_FOUND`(T001, 404) 존재.
- **FE `app/(tabs)/graph.tsx` 는 전부 mock**(`constants/graph-mock.ts`). 서버 호출 0건 → 계약을 지금 정하면 된다.
- **기존 `GET /sensors/history` + `Period` enum 은 소비자 0건** (mobile grep).
- **FE mock 축은 10칸이 아니라 24칸** (`graph-mock.ts:34-46`, `ANCHOR_STEP=6`). 전제 ③(10칸)이 우선이므로 **FE 축 컴포넌트 변경이 필요**하며 이건 BE 티켓 밖 → 관제탑이 FE에 전달 필요.

---

## 3. 설계

### 3.1 엔드포인트

**요약** — `GET /api/v1/tanks/{tankId}/graph/summary?metric=…`
토글과 무관하게 항상 `now-24h ~ now`.

```
연속형(TEMPERATURE·PH·ACTIVITY)  { metric, unit, max, avg, min, sampleCount, from, to }
암모니아                          { metric, worstLevel, abnormalCount, from, to }
```

**히스토리** — `GET /api/v1/tanks/{tankId}/graph/history?metric=…&interval=HOUR|DAY&cursor=<ISO>&size=10`

```
{ metric, interval, from, to, nextCursor, hasMore,
  points: [ { bucketStart, avg, min, max, count } ]   // 연속형
  points: [ { bucketStart, level, count } ]           // 암모니아 = MAX
}
```

- `cursor` = **배타적 상한(endAt)**. 생략하면 서버가 현재 버킷 경계로 채움.
- `from = cursor − size × interval`. **창은 데이터가 아니라 시간 격자로 자른다.**
- `nextCursor = from`, `hasMore` = `from` 이전 행 존재 여부(EXISTS 1회).

### 3.2 데이터 소스

| 구간 | 소스 |
|---|---|
| 닫힌 1h 버킷 | `sensor_reading_1h` |
| 진행 중 버킷 | `sensor_reading` 원본 |
| DAY 버킷 | 1h 24개 재집계 — `avg = SUM(avg_value×sample_count)/SUM(sample_count)`, `min=MIN(min_value)`, `max=MAX(max_value)` |
| 암모니아 버킷 | **`MAX(max_value)`** — `AmmoniaLevel` 서수가 위험도 오름차순(SAFE 0 / ALERT 1 / ALARM 2 / TOXIC 3, `AmmoniaLevel.java:25-28`)이라 MAX가 곧 최악 단계. 평균 금지 |
| 활동량 | `vision_result` 직접 집계 (§2.6 ENUM 제약) |

### 3.3 빈 데이터 응답 정책 【확정】

404를 기각하는 근거 — HTTP 404는 *"이 URI에 리소스가 없다"* 는 뜻인데, `/tanks/1/graph/summary?metric=PH` 의 리소스는 *"1번 어항의 pH 요약"* 이고 **그건 존재한다. 값이 비어 있을 뿐이다.** "24시간 동안 pH 측정 0건"은 유효한 답이고 정상 상태(센서 정비 중)에서도 나온다. 오류로 표현하면 FE를 재시도·에러토스트 경로로 보낸다. 그리고 FE가 "없는 기능"과 "데이터 없음"을 구분 못 하게 된다.

| 상황 | 응답 |
|---|---|
| 어항 없음 | **404** T001 |
| 지원 안 하는 metric | **400** C001 (기존 핸들러) |
| 어항 있음 · 창 안에 데이터 0건 | **200** |
| ↳ 연속형 통계 | `max/avg/min = null`, `sampleCount = 0` |
| ↳ 암모니아 통계 | `worstLevel = null`, **`abnormalCount = null`** ← 0 금지 |
| ↳ points | `[]` |
| ↳ from·to | 항상 채움 (창이 어디였는지 알아야 진단 가능) |

### 3.3.1 🔴 전제 1과 전제 6이 부딪힌다 — 24시간 요약의 창 경계

**문제** — 전제 1은 요약을 *"현재 시각 기준 24시간 이내 관측값으로만"* 계산하라고 한다. 그런데 `now − 24h` 는 **정시가 아니다**(예: 지금이 11:37 이면 창 하한이 어제 11:37).

전제 6("닫힌 버킷은 롤업에서")을 **글자 그대로** 적용하면 그 하한이 걸친 11시 버킷을 통째로 읽게 되고, **11:00~11:37 사이의 24시간보다 오래된 관측값이 요약에 섞인다.** 전제 1 위반이다. 창이 최대 1시간 넓어진다.

**해결 — 셋으로 쪼갠다.** 두 전제를 모두 정확히 만족한다.

```
   ├─ 잘린 앞끝 ─┤├──── 완전히 닫힌 버킷들 ────┤├─ 진행 중 ─┤
어제11:37    어제12:00                    오늘11:00      지금11:37
   원본에서 계산        롤업에서 읽음          원본에서 계산
```

| 구간 | 소스 | 이유 |
|---|---|---|
| 잘린 앞끝 (`now−24h` ~ 다음 정시) | **원본** | 버킷 일부만 필요하다. 롤업은 버킷 단위라 못 쪼갠다 |
| 완전히 포함된 닫힌 버킷 | **롤업** | 전제 6. 23개 행이면 끝난다 |
| 진행 중 버킷 (마지막 정시 ~ 지금) | **원본** | 전제 6이 명시한 그대로 |

**합치는 방법이 관건이다.** 소스가 셋인데 결과는 하나여야 하고, 평균끼리는 그냥 못 더한다. 그래서 {@link Aggregate} 를 **합·개수·최소·최대**로 들고 다니게 만들었다 — `merge` 가 결합법칙을 만족해 순서·개수와 무관하게 같은 답이 나온다. 같은 자료형이 **일 그래프의 가중평균**에도 그대로 쓰인다.

**비용도 이쪽이 낫다** — 원본만 읽으면 24시간치 최대 17,280행이지만, 이 방식은 롤업 23행 + 원본 최대 2×720행이다.

> 전제를 어긴 게 아니라 **둘이 겹치는 자리를 정확히 갈랐다.** 다르게 보시면 지적해 달라 — 대안은 "요약을 전부 원본에서 계산"(전제 6 무시, 정확·단순·느림)이다.

### 3.4 센서 상태 구분 — `lastReceivedAt` (미결 I)

> 📌 이전 판에서 §5 표에 한 줄로만 있고 본문이 없었다. 여기에 정식으로 옮긴다.

**무엇** — 요약·히스토리 응답 양쪽에 `lastReceivedAt` 필드를 하나 추가한다. 값은 **조회 창을 무시한**, 그 (어항, metric)의 가장 최근 `received_at` 이다. 한 번도 들어온 적 없으면 `null`.

**왜** — §3.3의 "200 + 빈 points + null 통계" 결정은 **의미가 전혀 다른 세 상태를 완전히 똑같은 응답 바디로 뭉갠다.**

| 상태 | 지금 해당하는 것 | `lastReceivedAt` |
|---|---|---|
| (a) 그 센서 데이터가 **한 번도** 없었다 | **PH · AMMONIA · ACTIVITY** (0행) | `null` |
| (b) 센서는 살아 있었는데 **창 안에만** 없다 | **TEMPERATURE** (26시간 끊김) | 값 있음, 창 밖 |
| (c) 어항이 방금 생성돼 아직 아무것도 없다 | 신규 온보딩 어항 | `null` |

이 필드가 있으면 FE가 **(a)는 "pH 센서 데이터가 없습니다", (b)는 "마지막 측정 7/31 16:11 · 26시간 전 · 연결 끊김"** 으로 정직하게 갈라 쓸 수 있다. 없으면 둘 다 똑같은 빈 화면이 되고, 사용자는 센서가 고장난 건지 원래 없는 건지 알 수 없다.

**논리적 근거** — 404를 기각한 이유가 *"FE가 없는 기능과 데이터 없음을 구분하지 못한다"* 였다. **그 논리를 한 단계 더 민 결과가 이 필드다.** 404를 없애 (기능 없음 / 데이터 없음)은 갈랐지만, 남은 (데이터 영영 없음 / 지금만 없음)은 아직 못 가른 상태다.

**비용** — 조회 1회. `SELECT MAX(received_at) WHERE tank_id=? AND sensor_type=?` 은 신규 인덱스 `(tank_id, sensor_type, received_at)`(§3.5)에 **정확히 덮여 인덱스 역방향 첫 행 1건**만 읽는다. 사실상 O(1). `ACTIVITY` 는 `vision_result` 의 `MAX(detected_at)` 이고 `uq_vision (tank_id, detected_at)` 이 덮는다.

**반대 근거도 적는다 (정직하게)**
- FE가 안 쓰면 죽은 필드가 된다.
- **기존 `GET /sensors/latest` 가 이미 센서별 `receivedAt`·`ageSeconds`·`stale` 을 준다.** FE가 거기서 (b)를 얻을 수 있으므로 중복이다.
- 다만 그 API에는 구멍이 둘 있다 — `latest-lookback-days: 7` 프루닝 때문에 **7일 넘게 조용한 센서는 응답에서 통째로 빠지고**(`SensorQueryService.java:49-58`), **`ACTIVITY`(`vision_result`)는 아예 다루지 않는다.** 그래프 화면이 필요로 하는 정보를 그래프 API가 자급하지 못한다는 뜻이다.

**권고** — 노출. 단 위 중복 논거가 실제로 있으므로 관제탑이 "FE가 `/latest` 를 쓰면 된다"고 판단하면 **빼도 설계가 깨지지 않는다.** 뺄 경우 §3.3 표는 그대로 유효하다.

### 3.5 새로 필요한 것

- **`sensor_reading_1h` 적재 잡** — `@Scheduled` 시간별, `received_at` 기준 닫힌 버킷을 `INSERT … ON DUPLICATE KEY UPDATE` 로 멱등 upsert. 재시작 공백 대비 lookback N시간 재기록.
- **마이그레이션 1건** — `sensor_reading` 에 `KEY (tank_id, sensor_type, received_at)`.
  - **새 테이블 불필요** — `sensor_reading_1h` 는 `V1__init.sql:159` 에 이미 존재.
  - **파일명 `V20260802_228__sensor_reading_received_at_index.sql`** — 워크트리 4개(`alert-engine`·`ai-report-194`·`feeder-195`·`graph-query-228`)와 DB `flyway_schema_history` 전부 대조 결과 `V20260801_1` 은 alert-engine이 사용 중(`V20260801_1__alert_measured_columns_and_tank1_clownfish_seed.sql`, DB 미적용), **`_2` 는 비어 있음**. 【확인】
  - `alert` 테이블은 건드리지 않음.
  - 파티션 테이블 `ADD INDEX` 는 MySQL 8에서 INPLACE. 로컬 36행 기준으로만 확인했고 **배포 DB 행 수는 미확인** 【추정】.

---

## 4. 설계 검증 (2단계) — 발견된 결함

### 🔴 V1. "빈 버킷 미전송" + "10칸" 은 양립 불가 — 데이터 기반 커서는 죽는다 【확인】

`SensorHistoryResponse.java:16-18` 이 못박은 규칙: *빈 버킷은 내려보내지 않는다.* 그런데 Pico는 5~10분씩 끊긴다(`SensorQueryService.java:42-43`).

`nextCursor` 를 "이번 페이지의 가장 오래된 point" 에서 뽑으면 —
- 그 구간에 데이터가 하나도 없으면 point 0개 → nextCursor 없음 → **더 과거에 데이터가 있어도 페이징이 영구히 막힌다.**
- 듬성듬성하면 스와이프 한 번의 시간 점프가 매번 달라져 x축이 어긋난다.

**→ 대응: 커서를 시간 격자에서 뽑는다(§3.1). 대가로 `hasMore` EXISTS 쿼리 1회 추가.**

### 🔴 V2. DAY 버킷 경계 타임존 — "오늘"이 오전 9시에 시작한다 【확인】

`received_at` 은 UTC이고 MySQL 세션 tz도 `+00:00`. 날짜로 절삭하면 하루가 **KST 09:00에 시작**한다. FE 축 라벨은 `"7/6"`·`"오늘"`(`graph-mock.ts:41-46, 86`)이라 사용자는 KST 자정을 기대한다. **일 그래프가 통째로 9시간 밀린다.**

**→ DAY 절삭은 KST 기준(+9h 후 절삭, −9h 복원). 요약(rolling 24h)은 영향 없음.** → 미결 G

### 🔴 V3. `abnormalCount = 0` 은 거짓말이다 【확인】

"이탈 횟수"는 카운트라 자연스럽게 0으로 초기화된다. 그런데 **"측정을 못 했다"와 "측정했는데 한 번도 안 벗어났다"는 정반대 의미**다. 0을 주면 화면에 "정상 이탈 0회"가 떠 안전하다고 읽힌다 — 센서가 죽었는데도.

암모니아 센서는 **지금 0행**이라 배포 즉시 나타나는 화면이다. **`null` 이어야 한다.** `sampleCount` 는 0이 정직하므로 0 유지.

### 🟠 V4. 이탈 횟수는 롤업으로 계산 불가능하다 【확인】

1h 롤업은 버킷당 max만 남기므로 전이가 소실된다. 정의도 모호하다 —
- 원본 행 수로 세면 5초 주기라 ALERT 1시간 = **720회**. 화면의 "3회"와 자릿수가 다르다.
- **전이(SAFE→비SAFE 상승 엣지)로 세야 사람이 읽는 숫자**가 된다.

**→ 이탈 횟수만은 24시간 원본을 스캔해 전이를 센다. 전제 ⑥의 예외가 필요하다.** → 미결 C

### 🟠 V5. 죽은 센서에서 무한 스와이프가 난다 【확인 · 설계 결함】

커서를 시간 격자에서 뽑으므로(V1 대응) `nextCursor` 가 데이터와 무관하게 계속 과거로 간다. **pH처럼 영구히 0행인 센서에서는 왼쪽으로 몇 번을 밀어도 빈 페이지가 무한히 나온다.** 3~4개 탭이 그 상태인 지금, 예외가 아니라 기본 동작이다.

**→ `hasMore` 를 권위 있는 값으로 만든다.** `from` 이전에 그 어항·센서 행이 하나라도 있는지 EXISTS로 확인, 없으면 `hasMore=false` + **`nextCursor=null`**. FE는 null이면 스와이프 중단. 데이터가 통째로 없는 센서는 첫 페이지에서 바로 확정된다.

### 🟠 V6. `SensorType` 을 파라미터로 쓰면 계약이 어긋난다 【확인】

`ACTIVITY` 는 `SensorType` 이 아니고(`vision_result`), `SALINITY` 는 자바 enum에 없으며, `WATER_LEVEL`·`FRESHWATER_LEVEL` 은 그래프 탭이 아니다. `SensorType` 을 그대로 받으면 **비그래프 값은 받아들이고 `ACTIVITY` 는 못 받는** 어긋난 계약이 된다.

**→ 별도 `GraphMetric { TEMPERATURE, PH, AMMONIA, ACTIVITY }` enum.** 각 값이 (소스 테이블, 집계 방식)을 들고 있어 암모니아 MAX·활동량 분기를 자연스럽게 흡수하고, SALINITY·WATER_LEVEL 은 자동으로 400이 된다. → 미결 H

### 🟠 V7. 요약을 롤업으로 계산하면 그래프와 미세하게 어긋난다 【확인】

`avg_value` 는 `DECIMAL(10,4)`(`V1__init.sql:163`). 가중평균은 저장 시 4자리로 잘린 값을 다시 쓰므로 원본 직접 AVG와 **최대 5e-5** 차이. 수온·pH 표시 자릿수 기준으로 무해.

단 **활동량은 다르다** — `activity_level` 이 `INT` 이고 애초에 ENUM에 `ACTIVITY` 가 없어 롤업에 못 들어간다. **활동량만 소스가 다른 비대칭**이 생긴다("모든 지표가 같은 경로"라는 인상은 틀렸다).

### 🟠 V8. 프루닝 하한에 여유폭이 없으면 데이터를 버린다 【확인】

§2.3 후반 참조.

### 🟡 V9. 롤업 잡을 붙여도 과거는 안 채워진다 【확인】

원본이 리플레이 36행(07-30)뿐이라 **배포 직후 24시간 요약도 히스토리도 빈다**(§2.5). 배치에 "기동 시 원본 전 구간 백필"을 넣어도 채울 게 없다. → 미결 B

---

## 5. 미결 (결정필요)

| # | 항목 | 결정 | 상태 |
|---|---|---|---|
| **B** | 초기 데이터 공백 | **시드·백필을 만들지 않는다. HW 복구를 기다린다.** 근거 — 가짜 데이터는 그래프가 도는 것처럼 보이게 할 뿐 검증된 게 아니고, 시연에서 진짜 센서값과 섞이면 구분이 안 된다. 대신 **빈 데이터 응답을 정확히** 만들고 **테스트로 두 경우를 다 덮는다.** 데이터 있는 경우는 **테스트 픽스처**로 검증하고 **운영 DB에는 절대 넣지 않는다.** 실데이터 확인은 HW 복구 후 | ✅ **확정** (2026-08-01) |
| **C** | 암모니아 "정상 이탈 횟수" | **24시간 원본을 스캔해 SAFE→비SAFE 상승 엣지 전이를 센다.** 행 수로 세면 1시간이 720회가 되어 화면의 "3회"와 자릿수가 다르다 | ✅ **확정** (2026-08-01) |
| **G** | DAY 버킷 자정 기준 | **KST.** 9시간 더해 절삭하고 되돌린다. 안 그러면 하루가 오전 9시에 시작해 통째로 밀린다 | ✅ **확정** (2026-08-01) |
| **H** | `GraphMetric` 별도 enum | **신설.** `TEMPERATURE · PH · AMMONIA · ACTIVITY` 4값. `SALINITY`·`WATER_LEVEL` 은 자동으로 400 | ✅ **확정** (2026-08-01) |
| ~~시간축~~ | | `received_at` | ✅ 확정 |
| ~~프루닝 조건~~ | | 양쪽 조건 + 상한 없음 | ✅ 확정 |
| ~~인덱스 마이그레이션~~ | | `V20260802_228` | ✅ 확정 |
| ~~빈 데이터 응답~~ | | 200 + 빈 points + null 통계 | ✅ 확정 |

### 남은 미결

| # | 항목 | 선택지 | 내 권고 | 상태 |
|---|---|---|---|---|
| **A** | 롤업 적재 방식 | ① `@Scheduled` 시간별 잡 + 기동 시 원본→롤업 재집계 ② 조회 시 lazy upsert ③ 롤업 포기·원본 직읽기 | **①** (②는 GET이 쓰기를 해 `readOnly` 가 깨지고 동시성 처리가 붙음. ③은 전제 ④⑥ 위반) | 🔵 **권고안 전제로 진행 중** |
| **J** | 프루닝 하한 여유폭 1일 | 승인 / 다른 값 | **1일** (EXPLAIN상 추가 비용 0) | 🔵 **권고안 전제로 진행 중** |
| **I** | `lastReceivedAt` 노출 | 노출 / 미노출 | **노출** — 근거·반대근거 전부 §3.4 | ⏳ 판단 대기 |
| **D** | 활동량 소스 비대칭 | ① `vision_result` 직접 집계 ② 롤업 ENUM에 `ACTIVITY` 추가 | **①** (②는 롤업 3테이블 ENUM ALTER 필요) | 🔵 권고안 전제 |
| **E** | 기존 `GET /sensors/history` + `Period` | ① 유지하고 `/graph/*` 신설 ② 삭제·대체 | **①** (소비자 0건이나 타 티켓이 쓸 수 있음) | 🔵 권고안 전제 |
| **F** | 틀린 주석 정리(§2.4) | ① 이번 MR에서 근거와 함께 수정 ② 별도 티켓 | **①** (다음 사람이 같은 함정에 빠짐. 다만 diff 증가) | ⏳ 판단 대기 |

> ⚠️ **A의 "기동 시 재집계"는 미결 B가 금지한 "백필"이 아니다.** B가 금지한 것은 **없는 값을 지어내는 가짜 데이터**다. 여기서 말하는 재집계는 **이미 `sensor_reading` 에 실제로 들어와 있는 행을 1h 버킷으로 묶어 옮기는 것**이라 새 사실을 만들지 않는다. 이게 없으면 배포 이전에 실제로 수신된 데이터가 그래프에서 영원히 안 보인다. **해석이 다르면 지적해 달라.**

### 5.1 테스트 정책 (미결 B 확정에 따름)

- **데이터 없는 경우와 있는 경우를 둘 다 덮는다.** 지금 실데이터가 0건이라 "빈 응답" 경로가 오히려 기본 경로다.
- **데이터 있는 경우는 테스트 픽스처로 넣는다. 운영 DB에는 절대 넣지 않는다.**
- 최소 커버리지:
  - 데이터 0건 → 200 · `points=[]` · 연속형 `max/avg/min=null`·`sampleCount=0` · 암모니아 `worstLevel=null`·**`abnormalCount=null`**
  - 어항 없음 → 404 T001 / 지원 안 하는 metric(`SALINITY`·`WATER_LEVEL`) → 400 C001
  - 가중평균이 단순평균과 **다른** 픽스처(버킷별 표본 수를 일부러 다르게)
  - KST 자정 경계 — UTC 절삭이면 틀리는 시각대의 픽스처
  - 암모니아 상승 엣지 — 연속 비SAFE가 1회로 세지는지, SAFE로 내려갔다 다시 오르면 2회인지
  - 커서 — 빈 구간을 건너뛰어도 창이 정확히 10칸씩 밀리는지, 더 과거 데이터가 없으면 `hasMore=false`·`nextCursor=null` 인지
- **실데이터 확인은 HW 복구 후.** 그 전까지 "동작 확인됨" 이라고 쓰지 않는다.

---

## 6. 현재 상태 (2026-08-01 20:05 KST)

**작업 트리 (전부 untracked · 커밋 0건 · 푸시 0건)**

| 파일 | 상태 |
|---|---|
| `docs/be/S15P11E205-228-graph-query-design.md` | 이 문서 |
| `backend/.../db/migration/V20260802_228__sensor_reading_received_at_index.sql` | ✅ **DDL 검증 통과** (§7-1) |
| `backend/.../graph/dto/GraphMetric.java` | ✅ 컴파일 통과 (§7-2) |
| `backend/.../graph/dto/GraphInterval.java` | ✅ 컴파일 통과 (§7-2) |
| `backend/.../graph/dto/GraphSummaryResponse.java` | ✅ 컴파일 통과 (§7-2) |
| `backend/.../graph/dto/GraphHistoryResponse.java` | ✅ 컴파일 통과 (§7-2) |
| `backend/.../graph/repository/SensorRollupRepository.java` | ✅ 컴파일 + **SQL 실측 검증** (§7-3) |
| `backend/.../graph/service/SensorRollupService.java` | ✅ 컴파일 통과 (§7-3) |
| `backend/.../graph/service/SensorRollupScheduler.java` | ✅ 컴파일 통과 · ⚠️ **부팅 미검증** (§7-3) |
| `backend/.../graph/config/GraphSchedulingConfig.java` | ✅ 컴파일 통과 · ⚠️ **부팅 미검증** (§7-3) |

### 6.1 롤업 upsert SQL 실측 검증 【확인】

`sensor_reading`·`sensor_reading_1h` 의 <b>일회용 사본</b>(`CREATE TABLE … LIKE`, 파티션까지 동일)에 픽스처를 넣고 실제 upsert 를 돌린 뒤 즉시 `DROP` 했다. **실제 테이블은 건드리지 않았고 잔여물 0건 확인.** Testcontainers 를 쓰지 않으므로 테스트 락과 무관하다.

| 검증 항목 | 결과 |
|---|---|
| 시간 절삭 `CAST(DATE_FORMAT(received_at,'%Y-%m-%d %H:00:00') AS DATETIME)` | ✅ `01:00`·`02:00` 버킷 정확 |
| **진행 중 버킷 제외** (상한 = 현재 시각 버킷 시작) | ✅ 03시 행(99.0)이 안 들어감 |
| **멱등성** — 같은 구간 재실행 | ✅ 행 수 3 유지, 값 동일 |
| **늦게 들어온 행 반영** — 01시에 1건 추가 후 재집계 | ✅ `count 3→4` · `avg 22→23` · `max 24→26` |
| `ON DUPLICATE KEY UPDATE … VALUES()` (MySQL 8 deprecated 문법) | ✅ 정상 동작 |
| `GROUP BY` 에서 SELECT 별칭 `bucket_start` 참조 | ✅ 정상 |

#### 🔴 여기서 발견한 함정 — 가중평균이 단순평균과 실제로 크게 다르다

표본 수가 다른 버킷(3건 / 1건)으로 재집계했더니:

```
가중평균 SUM(avg×count)/SUM(count) = 24.40
단순평균 AVG(avg_value)             = 26.50     ← 2.1 차이
```

**전제 5(단순평균 금지)가 이론이 아니라 실측으로 확인됐다.** Pico 가 5~10분씩 끊겨 버킷마다 표본 수가 실제로 들쭉날쭉하므로, 일 그래프에서 단순평균을 쓰면 <b>표본이 적은 시간대가 과대 대표</b>된다.

#### 🟠 또 하나 — 암모니아 버킷의 `avg_value` 는 의미 없는 값이 저장된다

같은 upsert 로 암모니아도 집계되므로 `avg_value = 0.6667`(SAFE·SAFE·ALARM 의 평균) 같은 값이 <b>실제로 테이블에 들어간다.</b> 우리는 암모니아를 읽을 때 `max_value` 만 쓰므로 동작에는 문제가 없다. **문제는 나중에 이 컬럼을 무심코 쓰는 사람이다** — 등급의 평균은 물리적 의미가 없다.

- 지금 조치 — 조회 코드가 `GraphMetric.isLevel()` 로 갈라 **암모니아는 `max_value` 만 읽는다.** 컬럼 자체는 남긴다(upsert 를 지표별로 쪼개면 쿼리가 둘로 늘고 얻는 게 없다).
- 남길 것 — 이 사실을 조회 코드와 여기 양쪽에 적어 둔다.

**빌드 상태** — `./gradlew compileJava compileTestJava` **BUILD SUCCESSFUL**(베이스라인 8초 / 증분 3초). 테스트는 아직 안 짰으므로 `test` 태스크는 미실행.

**구현 중 걸린 함정 1건 【확인】** — `GraphMetric` 에서 단위 상수를 enum 본문의 `private static final` 로 두고 enum 상수 생성자 인자로 쓰니 **`illegal forward reference` 로 컴파일이 막혔다.** enum 상수가 static 필드보다 먼저 초기화되기 때문이다. 중첩 클래스 `Unit` 으로 옮겨 해결. 같은 실수를 반복하지 않도록 그 이유를 코드 주석에 남겼다.

**설계 대비 확정된 세부**

- 단위 문자열은 `TelemetryMapper` 가 `sensor_reading.unit` 에 실제로 넣는 값과 일치시켰다 — `C` · `pH` · `LEVEL`, `ACTIVITY` 는 `null`(무차원). 새로 지어내면 `/sensors/latest` 와 `/graph` 의 단위가 갈라진다.
- **`HOUR` 절삭은 타임존이 필요 없다** — KST 오프셋이 정확히 +9시간(분 단위가 아님)이라 UTC 정시와 KST 정시가 같은 순간이다. **KST 처리는 `DAY` 에만 필요하다.**
- `nextCursor` 와 `hasMore` 는 `GraphHistoryResponse.of()` 한 곳에서 같이 정한다. 둘이 어긋나면 클라이언트가 멈출 수 없다.
- 응답 DTO에 `@JsonInclude(NON_NULL)` 을 **붙이지 않았다.** 데이터가 없을 때 `"avg": null` 이 보여야 클라이언트가 명시적으로 다룰 수 있고, 필드를 통째로 빼면 오타·계약 변경과 구분되지 않는다.
- `abnormalCount` 는 `int` 가 아니라 **`Integer`** — null 을 표현해야 하기 때문이다(V3).

**마이그레이션 DDL 검증 【확인】** — 로컬 DB에서 `CREATE TABLE sensor_reading_idxcheck LIKE sensor_reading` 로 파티션까지 동일한 일회용 사본을 만들어 `ALTER` 를 실제로 적용했다. 같은 명령에서 즉시 `DROP` 했고 `SHOW TABLES LIKE '%idxcheck%'` 로 잔여물 0건 확인. **운영·개발 DB의 `sensor_reading` 은 건드리지 않았다**(Flyway 이력이 어긋나므로).

- 파티션 테이블에 `ADD KEY` 정상 적용
- 인덱스 컬럼 순서 `tank_id(1) · sensor_type(2) · received_at(3)` 확인
- `EXPLAIN SELECT MAX(received_at) WHERE tank_id=? AND sensor_type=?` → **`No matching min/max row`** = 옵티마이저가 인덱스 MIN/MAX 최적화로 테이블을 읽지 않고 끝냈다. **§3.4 `lastReceivedAt` 의 "사실상 O(1)" 주장이 실측으로 뒷받침된다.**

**남은 구현** — §7의 2~8단계. 브랜치 `be-feature/S15P11E205-228-graph-query`, origin/develop 최신 반영 상태.

---

### 6.1.1 암모니아 상승 엣지 카운팅 실측 검증 【확인】

미결 C 확정안(SAFE→비SAFE 상승 전이)을 `LAG` 윈도우 함수로 구현하고, 일회용 사본에서 네 경우를 확인했다. 잔여물 0건.

픽스처 — `SAFE SAFE ALARM ALARM SAFE TOXIC SAFE`

| 경우 | 기대 | 실측 |
|---|---|---|
| 정상 시나리오 | **2** (상승 전이) | ✅ 2 — **행 수로 세면 3** 이 나온다(같은 쿼리로 동시 확인) |
| 데이터 0건 | **NULL** (0 아님) | ✅ NULL |
| 전 구간 SAFE | **0** (NULL 아님) | ✅ 0 |
| 창 시작부터 이미 비SAFE | **1** | ✅ 1 |

**세 번째와 두 번째의 구분이 핵심이다.** `0` = "측정했는데 한 번도 안 벗어났다", `NULL` = "측정을 못 했다". 둘을 뭉개면 **센서가 죽었는데 화면에 "정상 이탈 0회" 가 떠서 안전하다고 읽힌다**(V3).

**네 번째도 그냥 넘길 수 없다.** 창 첫 행이 이미 비SAFE 인데 안 세면, **24시간 내내 TOXIC 이었던 최악의 경우가 0회로 표시된다** — 가장 위험한 상황이 가장 안전해 보인다.

> 이 값만은 롤업으로 계산이 불가능하다(버킷당 max 만 남아 오르내림이 소실). 여기만 원본 24시간 스캔이다.

### 6.2 develop 동기화 상태 (2026-08-02 오후) 【확인】

```
내 HEAD        1890459   (커밋 0건 — 작업 트리에 untracked 파일만)
origin/develop d430b46
behind 5 / ahead 0
```

**관제탑 공지는 "190 이 파일 5개" 였지만, 내 브랜치 기준으로는 5커밋·61파일이 들어온다.** 186 알림 엔진 2커밋이 같이 딸려 온다.

| 커밋 | 내용 |
|---|---|
| `d430b46` | Merge 190 |
| `8703329` | **190** 사용자 알림 설정 — 조회·저장 API · 발송 필터 · 온보딩 기본행 |
| `d0308bc` | Merge 186 |
| `2fd12a4` | **186** 이상 판정 엔진 · Redis 판정 상태 · FE payload 계약 |
| `fb0df56` | **186** FCM 알림 발송 계층 |

#### 충돌 위험 점검 — 실질 위험 0 【확인】

| 항목 | 결과 |
|---|---|
| 내가 수정한 **기존(tracked) 파일** | **0개.** 전부 신규 파일이라 텍스트 충돌이 날 자리가 없다 |
| develop 의 `graph/` 패키지 | **없음** — 패키지 통째로 내 것이다 |
| develop 의 `sensor_reading_1h` 사용 | **0건** — 롤업은 여전히 나 혼자 쓴다 |
| develop 의 `@EnableScheduling`·`@Scheduled` | **0건** — `GraphSchedulingConfig` 중복 아님 |
| 마이그레이션 파일명 | develop 에 `V20260802_190__user_notification_setting.sql`. 내 `V20260802_228__…` 과 안 겹침 |
| `sensor/entity/SensorType` 값 | **그대로** `TEMPERATURE·PH·AMMONIA·WATER_LEVEL·FRESHWATER_LEVEL`. SALINITY 없음 → `GraphMetric` javadoc 유효 |

#### 🔴 내 시간축 근거 파일이 바뀌었다 — 결론은 무사하다

`TelemetryService.java` 가 +29행 변경됐다. **핵심 줄은 그대로다.**

```java
LocalDateTime receivedAt = LocalDateTime.now(ZoneOffset.UTC);   // 내 브랜치 79행 → develop 90행
```

바뀐 것은 `AlertPipeline` 주입과 저장 후 `alertPipeline.process(...)` 호출뿐이다. **`received_at` 의 의미·생성 방식은 손대지 않았다** → §2.1 시간축 결정 그대로 유효.

> **📌 내 정정이 틀렸던 건** — 관제탑이 "TelemetryService 90행" 이라고 했을 때 내가 "79행이고 90행은 `saveAll` 이다" 라고 정정했다. **내가 본 건 리베이스 전 브랜치였고 관제탑은 develop 을 보고 있었다. develop 기준 90행이 맞다.** 리베이스 후에는 90행이 된다.

**덤으로 확인된 것** — develop 의 `TelemetryService` 주석이 독립적으로 같은 결론에 도달해 있다:
> *"sensor_reading.received_at 은 우리 서버가 찍은 시각이라 기기 시계와 무관하고, now() − received_at 으로 신선도를 실제로 판정할 수 있다. ⚠️ 이번 브랜치 범위 밖이다 — 별도 티켓으로 뺀다."*

186 이 `received_at` 기반 신선도 판정을 별도 티켓으로 미뤄 뒀다. **-228 이 그 축을 먼저 쓰는 셈이다.**

#### 🟠 리베이스 후로 미룬 작업 — `application.yml`

develop 의 `application.yml` 75행에 이미 `sensor:` 블록이 있다(`stale-threshold-seconds` 등). 코드베이스 관례상 튜너블은 `${ENV:기본값}` 으로 yml 에 둔다.

**그런데 지금 편집하면 안 된다.** 내 `sensor.rollup.*` 은 전부 `@Value` 기본값으로 동작하므로 급하지 않고, **지금 tracked 파일을 고치면 작업 트리가 더러워져 리베이스가 막힌다**(관제탑 규칙). 186 도 같은 파일의 `fcm:` 블록을 고쳤으므로 충돌 여지도 있다.

→ **리베이스 후 `sensor:` 블록 끝에 `rollup:` 하위 블록을 추가한다.**

```yaml
  rollup:
    cron: ${SENSOR_ROLLUP_CRON:0 5 * * * *}
    lookback-hours: ${SENSOR_ROLLUP_LOOKBACK_HOURS:6}
    pruning-margin-days: ${SENSOR_ROLLUP_PRUNING_MARGIN_DAYS:1}
    rebuild-on-startup: ${SENSOR_ROLLUP_REBUILD_ON_STARTUP:true}
```

#### 🟡 `SensorType` 이 이제 두 개다

develop 에 `notification/entity/SensorType` 이 새로 생겼고 `alert/service/SensorTypeBridge` 가 둘을 잇는다. **내 `GraphMetric` 은 `com.smartfishtank.sensor.entity.SensorType` 을 명시적으로 import 하므로 모호성은 없다.** 다만 다음 사람이 헷갈릴 수 있으니 적어 둔다 — **`sensor_reading.sensor_type` 에 대응하는 것은 `sensor.entity` 쪽이다.**

#### 2026-08-02 오후 2차 — 189 알림 조회 계층 머지 (`9befd0f`, behind 7)

관제탑이 짚은 변경 셋을 전부 대조했다. **내가 고칠 것은 없다.**

| 관제탑 경고 | 실측 결과 | 조치 |
|---|---|---|
| `GlobalExceptionHandler` 가 없는 경로에 **404**(예전 500) | 새로 잡는 건 `NoResourceFoundException`·`NoHandlerFoundException` 뿐. **내가 의존하는 `MethodArgumentTypeMismatchException` → `INVALID_INPUT_VALUE`(400) 경로는 그대로**(65~71행) | **없음.** `GraphMetric` 오타 → 400 가정 유효 |
| `SecurityConfig.PUBLIC_PATHS` 에 alerts 추가 → 같은 배열 편집 시 충돌 | **`"/api/v1/tanks/**"` 가 이미 45행에 있다**(-58 전까지 임시 개방). 내 엔드포인트는 `/api/v1/tanks/{tankId}/graph/*` 라 **이미 덮인다** | **없음 — 편집하지 마라.** ↓ |
| `AlertMessageFactory` 제목 생성 시그니처 변경 | 내 코드가 안 쓴다 | **없음** |
| `ErrorCode` 수정 | 내가 쓰는 `INVALID_INPUT_VALUE`·`TANK_NOT_FOUND`·`RESOURCE_NOT_FOUND` 전부 그대로. **내가 새로 추가하는 코드는 0개** | **없음 — enum 충돌 위험 없음** |

> 🔴 **`SecurityConfig` 에 `/graph` 줄을 추가하지 마라.** `"/api/v1/tanks/**"` 가 이미 통과시킨다.
> 189 주석이 설명하듯 `/api/v1/alerts` 가 두 줄을 필요로 한 건 **`/alerts/**` 가 `/alerts` 자체를 매칭하지 않기** 때문인데,
> 내 경로는 `/tanks/` 뒤에 반드시 세그먼트가 더 있어 그 함정에 해당하지 않는다.
> 불필요한 줄을 넣으면 **얻는 것 없이 관제탑이 경고한 충돌만 실제로 만든다.**

**✅ 미해결 항목 하나가 여기서 닫혔다** — 189 가 `ThresholdQueryService.getThresholds(tankId, userId)` 를 붙였다.
§1.7 의 "FE 가 그래프에 정상 범위 밴드를 그리려고 임계값을 요청할 수 있다" 는 **그래프 API 가 아니라 189 가 답한다.**
→ **밴드는 -228 범위 밖으로 확정.** 그래프 API 에서 임계값을 중복 제공하지 않는다.

#### 리베이스 계획

- **지금 하지 않는다.** 관제탑 지시 대기.
- 순서 — 구현·테스트 완료 → 커밋 → `origin/develop` 로 리베이스 → `application.yml` 편집 → 재빌드.
- `ahead 0` 이라 리베이스는 사실상 fast-forward 다. 커밋 전인 지금은 untracked 파일뿐이라 트리가 깨끗하다.

---

## 7. 구현 순서 (착수 승인됨 · 2026-08-01)

관제탑 지시: *"구현은 그대로 진행해라. 데이터가 없다고 코드를 안 만들 이유는 없다."*

1. `V20260802_228__sensor_reading_received_at_index.sql` — `KEY (tank_id, sensor_type, received_at)` 1건
2. `GraphMetric` enum (`TEMPERATURE·PH·AMMONIA·ACTIVITY`) + 요약·히스토리 DTO
3. `sensor_reading_1h` 적재 잡 — `received_at` 기준 · 멱등 upsert · 기동 시 원본→롤업 재집계
4. 리포지토리 쿼리 — **`received_at` 범위 + `measured_at >= from−1일` 하한을 반드시 같이 건다.** 하나라도 빠지면 §2.3이 무너진다
5. 서비스 — 닫힌 버킷=롤업 / 진행 중=원본 · DAY는 **가중평균** · 암모니아는 **MAX** · DAY 절삭은 **KST**
6. 커서 페이징 — 시간 격자 기반 · `hasMore` EXISTS · 없으면 `nextCursor=null`
7. 암모니아 이탈 횟수 — 24시간 원본 스캔 · **상승 엣지 전이**
8. 테스트 (`@DisplayName` 한국어) — 커버리지는 §5.1

**규율**
- ⏰ **18시 이후에는 gradle 빌드·테스트를 새로 시작하지 않는다**(운영 규율 3). 파일 작성은 디스크에 남으므로 계속해도 된다. **첫 빌드는 다음 세션 시작에 돌린다.**
- 🚫 **커밋·푸시는 관제탑 허락 후.** 메시지 `[be-feature] 요약 (S15P11E205-228)`, **Co-Authored-By Claude 금지**
- 🚫 **`alert` 테이블 금지**(-186 ALTER 중) · **운영 DB에 테스트 데이터 금지**
- ✅ 식별자는 영어, 한국어는 주석·`@DisplayName` 에만
- 📝 작업을 멈출 때마다 **맨 위 세 줄 요약 갱신**

---

## 8. 참고 파일·행

| 대상 | 위치 |
|---|---|
| `receivedAt = now(UTC)` | `backend/.../sensor/service/TelemetryService.java:79` |
| 기존 이력 조회·스큐 패치 | `backend/.../sensor/service/SensorQueryService.java:60-74, 116-144` |
| 네이티브 쿼리 규칙·버킷 절삭 | `backend/.../sensor/repository/SensorReadingRepository.java:50-64, 101-150` |
| 빈 버킷 미전송 규칙 | `backend/.../sensor/dto/SensorHistoryResponse.java:16-18` |
| 암모니아 등급 서수 | `backend/.../sensor/entity/AmmoniaLevel.java:25-28` |
| `SensorType` (SALINITY 없음) | `backend/.../sensor/entity/SensorType.java:4` |
| 400 처리 | `backend/.../common/exception/GlobalExceptionHandler.java:63-73` |
| `TANK_NOT_FOUND` | `backend/.../common/exception/ErrorCode.java:21` |
| `sensor_reading` DDL·파티션 | `backend/src/main/resources/db/migration/V1__init.sql:129-146` |
| `sensor_reading_1h` DDL | `backend/src/main/resources/db/migration/V1__init.sql:159-168` |
| Flyway out-of-order 근거 | `backend/src/main/resources/application.yml:26-40` |
| MySQL tz 설정 | `docker-compose.yml:21` |
| FE 그래프 화면(전부 mock) | `mobile/app/(tabs)/graph.tsx` |
| FE 축 24칸·앵커 | `mobile/constants/graph-mock.ts:34-46` |
