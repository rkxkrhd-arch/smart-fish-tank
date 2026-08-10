# S15P11E205-230 — 기기 오프라인 감지 설계서

> **한 것** — **구현 완결.** 2026-08-02 관제탑이 공용 파일 4건을 승인해 끊김·복구 알림 경로를 끝까지 연결했다. 앞선 11개 파일은 `44eba64` 로 커밋돼 MR 55 에 들어가 있고, 그 뒤 추가분은 수정 4 + 신규 4다.
> **다음 할 것** — 전체 테스트 통과 확인 → 관제탑에 보고(관제탑이 같은 브랜치에 2차 커밋을 얹으면 MR 55 가 갱신된다).
> **막힌 것** — 없다. ④(인덱스 마이그레이션)만 `-228` 소유로 넘겨 뒀고, **없어도 기능은 정확히 동작한다**(비용만 다르다).

### 파일 소유 규칙 (2026-08-02 관제탑)

**내 소유 — 알리지 않고 고친다:** `device/` 전체 · `common/scheduling/` 전체 · `AlertTitleResolver` · `PushType` · `NotificationType` · `alert/domain/Alert`
**남의 소유 — 손대지 않는다:** `MqttClientManager`·`MqttTopics`({@code -195}) · `sensor/TelemetryService`·`TelemetryMapper`({@code -232}) · `tanksetting/`({@code -229}) · `graph/`({@code -228})
그 밖의 파일이 필요하면 **한 문장으로 알리고 멈추지 않고 계속 진행**한다.

---

## 0. 구현 진행 (2026-08-02)

**작성 완료 · 컴파일 통과 · 공용 파일 수정 0건**

| 파일 | 역할 |
|---|---|
| `common/scheduling/SchedulingProperties.java` | `scheduling.poolSize` 기본 3 |
| `common/scheduling/SchedulingConfig.java` | `@EnableScheduling` + `TaskScheduler` 풀 (**공용 인프라**) |
| `device/DeviceWatchdogProperties.java` | `watchdog.*` 임계·대상 |
| `device/DeviceWatchdogConfig.java` | 프로퍼티 등록 |
| `device/domain/MonitoredDevice.java` | PICO · JETSON + 한국어 라벨 |
| `device/domain/WatchTarget.java` | 감시 대상 어항 + 확인된 기기 |
| `device/domain/OfflineState.java` | Redis 상태 레코드 |
| `device/repository/DeviceLivenessRepository.java` | 네이티브 조회 2개 (읽기 전용) |
| `device/service/DeviceLivenessProbe.java` | **대상 선정 + 생존 판정 — 핵심 로직** |
| `device/service/OfflineStateStore.java` | Redis 상태 (읽기 실패는 던지고 쓰기 실패는 삼킴) |
| `device/service/DeviceOfflineMessages.java` | 문구 |
| `test/.../DeviceLivenessProbeTest.java` | 16케이스 (경계·음수나이·대상병합) |
| `test/.../OfflineStateStoreTest.java` | 6케이스 (실패 정책) |
| `test/.../DeviceOfflineMessagesTest.java` | 6케이스 |

**테스트 실행 결과 (2026-08-02 11:17)** — `com.smartfishtank.device.*` **28건 전부 통과, 실패·에러 0.**
종료코드가 아니라 `build/test-results/test/*.xml` 산출물로 확인했다(이유는 아래 ⚠️).

⚠️ **`/tmp/e205/runtest.sh` 에 버그가 있다 — 테스트가 한 줄도 실행되지 않는다.**
`pkill -f GradleDaemon` 의 `-f` 는 전체 커맨드라인을 보는데, 그 pkill 을 담은 `bash -c '…'` 와
그것을 인자로 단 `flock` 의 커맨드라인에 {@code GradleDaemon} 문자열이 그대로 들어 있다.
**스크립트가 자기 자신을 죽인다.** `[lock] 획득` 만 찍히고 gradle 도 `[lock] 해제` 도 없다.
파이프로 받으면 종료코드가 0으로 보여 <b>조용한 거짓 성공</b>이 된다 — 여덟 세션 전부 해당한다.
고치는 방법은 `./gradlew --stop` 으로 바꾸거나 `pkill -f '[G]radleDaemon'` 대괄호 트릭이다.
관제탑에 보고했고, 그 전까지는 <b>같은 락 파일을 직접 잡아</b> 돌린다(직렬화를 우회하지 않는다).

**2차분 (2026-08-02 승인 후) — 공용 파일 수정 4 + 신규 4**

| 파일 | 역할 |
|---|---|
| `alert/domain/Alert.java` | `device()` 팩터리 추가 (승인 ①) |
| `notification/entity/NotificationType.java` | `DEVICE_ONLINE` 추가 (승인 ②) |
| `notification/entity/PushType.java` | `of()` 에서 `DEVICE_ONLINE` → `DEVICE_OFFLINE` 으로 접기 (승인 ③) |
| `alert/service/AlertTitleResolver.java` | `typeOnlyTitle` 이 `stage` 를 보게 수정 (승인 ⑤) |
| `device/service/DeviceOfflineAlerts.java` | `alert` 행 생성 + `AlertNotifier` 호출 |
| `device/scheduler/DeviceWatchdogScheduler.java` | `@Scheduled` 진입점 + **상태 전이 기계** |
| `test/.../DeviceWatchdogSchedulerTest.java` | 전이표 11케이스 (실패 경로 포함) |
| `test/.../DeviceOfflineAlertsTest.java` | 7케이스 (행 모양·축·밀리초·목록 제목) |

**전체 테스트 (2026-08-02 11:59, 3분 9초)** — **클래스 33 · 테스트 377 · 실패 0 · 에러 0.**
직전 초록불(31클래스 358건) 대비 +2클래스 +19건이 이번 2차분이다. `device.*` 소계는 46건.
집계는 종료코드가 아니라 `build/test-results/test/*.xml` 산출물에서 뽑았다.

✅ **작성한 테스트 28건 전부 통과했다**(위 실행 결과). 다만 **전체 테스트(`-186`·`-189`·`-190` 것 포함)는 아직 돌리지 않았다** — 남은 2개 파일을 쓴 뒤 커밋 직전에 인자 없이 한 번 돌린다.

작성 2026-08-01 · 브랜치 `be-feature/S15P11E205-230-device-offline` · 기준 `origin/develop d0308bc`

---

## 1. 문제

`NotificationType.DEVICE_OFFLINE` · `PushType.DEVICE_OFFLINE` 이 이미 정의돼 있고 FE 도 아이콘을 붙여 뒀지만, **그 값을 만드는 코드가 백엔드에 한 줄도 없다.** develop 전체에 `@Scheduled` 가 0건이라 주기 작업 인프라 자체가 없다.

기기가 끊길 때 하드웨어는 우리에게 아무것도 보내지 않는다. Pico 의 LWT 토픽(`status/connection`)이 계약에는 있지만 `MqttClientManager.connectComplete` 의 구독 목록에 없다(`MqttClientManager.java:118`, 주석 "state · status/connection · ack 는 핸들러가 생긴 뒤에 추가한다"). 즉 **OFFLINE 통보는 오지 않는다. 안 오는 것을 우리가 재야 한다.**

운영 서버 증상: 마지막 센서 수신이 어제 07:11 UTC, 27시간 넘게 끊겼는데 알림 0건.

---

## 2. 생존 근거 — 코드로 확인한 사실

두 후보는 **서로 다른 기기**를 가리킨다. 하나로 합칠 수 없다.

| | Pico (센서 모듈) | Jetson (카메라 모듈) |
|---|---|---|
| 발행 토픽 | `smartfishtank/e205/telemetry` (5초) | `smartfishtank/e205/heartbeat` (30초) |
| 근거 컬럼 | `sensor_reading.received_at` | `device.last_seen_at` |
| 값을 찍는 주체 | **서버** `LocalDateTime.now(ZoneOffset.UTC)` (`TelemetryService.java:90`) | **Jetson 자신**의 `sentAt` (`HeartbeatService.java:59-61`) |
| 시계 신뢰도 | 서버 시계라 기기와 무관 — 안전 | UTC+`Z` 정확 (2026-07-30 실측). 보정 없음 |
| `device` 테이블 행 | **없다** | tank 1 · `JETSON` 1행 (`V20260730_1` 시드) |

**Pico 는 `device` 테이블에 행이 없다.** `device_type` ENUM 에 `RPI5` 자리는 있지만 시드가 `JETSON` 하나뿐이고(`grep "INSERT INTO device"` = 1건), heartbeat 를 발행하는 것도 Jetson 뿐이다(`HeartbeatPayload` javadoc, `MqttTopics.heartbeat()` javadoc). 그래서 **Pico 생존을 `device.last_seen_at` 으로 재면 영원히 "한 번도 살아 있던 적 없음"** 이 된다.

반대로 **Jetson 생존을 `sensor_reading` 으로 재면 안 된다.** Jetson 은 센서값을 발행하지 않는다.

### 🔴 `measured_at` 은 어디에도 쓰지 않는다

Pico 가 한국 시각을 재놓고 UTC 라벨을 붙여 보낸다(2026-08-01 HW 담당자 확인, 실측 `clockSkewSeconds 32398~32399`). `now - measured_at` 은 약 **-9시간**이라 나이가 음수가 되고, 어떤 임계를 걸어도 **영원히 신선하다고 판정된다.** 이미 세 군데가 같은 함정을 문서화하고 있다 — `SensorQueryService.java:98-100`, `V20260801_1` 주석, `AlertNotifier.payload` javadoc.

이 설계는 `measured_at` 을 **판정에도, 조회 조건에도, 파티션 프루닝에도** 쓰지 않는다(프루닝을 어떻게 대신하는지는 §6.2).

---

## 3. 공용 스케줄러 인프라 (`-228` · `-195` 가 함께 쓴다)

`@EnableScheduling` 이 없어 이 티켓이 인프라를 세운다. **이 티켓 전용으로 만들지 않는다** — `S15P11E205-228`(롤업 배치)과 `S15P11E205-195`(급여 예약 실행)이 곧 같은 것을 쓴다.

```
com.smartfishtank.common.scheduling
  SchedulingConfig.java      @Configuration @EnableScheduling + TaskScheduler 빈
  SchedulingProperties.java  prefix "scheduling"
```

**설계 결정**

- **`SmartFishTankApplication` 에 `@EnableScheduling` 을 붙이지 않는다.** 그 파일은 모든 브랜치가 지나가는 공용 파일이라 충돌 지점이다. 별도 `@Configuration` 은 컴포넌트 스캔으로 동일하게 동작하고 충돌이 0이다.
- **`TaskScheduler` 빈을 명시한다.** Spring 의 `@Scheduled` 기본 스케줄러는 **단일 스레드**다. 그대로 두면 `-228` 의 롤업 배치가 30초를 잡아먹는 동안 우리 워치독 틱이 밀린다. 기본 풀 3(워치독 + 롤업 + 급여) · `scheduling.poolsize` 로 조정.
- `setWaitForTasksToCompleteOnShutdown(true)` · `setAwaitTerminationSeconds(20)` — 배포 중 롤업이 반쯤 끊기지 않게 한다.
- `ErrorHandler` 는 **로깅만** 한다. 다시 던지면 `fixedDelay` 작업이 영구히 멈춘다.
- 스레드 이름 접두사 `sched-` — 로그에서 Paho 콜백 스레드(`MQTT Call:`)와 구분된다.

**⚠️ 인스턴스 1대 전제다.** 지금 EC2 는 앱 1개(8081)라 중복 실행이 없다. 2대로 늘리면 같은 알림이 2배로 나가므로 그때 ShedLock 을 넣어야 한다. **지금 넣지 않는다** — `build.gradle` 은 공용 파일이고 현재 필요가 없다.

---

## 4. 임계 시간 — 플래핑을 감안한 근거

> **🔴 여기서 말하는 "임계" 는 시간이지 센서값이 아니다.** 수질 임계(도감 범위 ± 여유폭, 수온 ±1.0 · pH ±0.3)는 `SpeciesThresholdResolver` 와 `AlertProperties.Margin` 의 것이고 **이 티켓은 그 계산에 관여하지 않는다.** 2026-08-01 FE 임계값 논쟁이 백엔드 기준(도감 기반)으로 결론났지만 이 설계에는 영향이 없다 — 근거 입력이 `received_at` · `last_seen_at` 두 시각뿐이고 센서값을 읽지 않는다.
>
> 설정 이름이 비슷해 보여도 축이 다르다: `watchdog.pico.threshold`(Duration, 15분) ↔ `alert.margin.temperature`(BigDecimal, 1.0℃). prefix 도 타입도 겹치지 않는다.

2026-07-30 실측(`DedupProfile` javadoc):

```
Pico    04:51 연결 → 04:54 끊김 → 05:02 연결 → 05:05 끊김 → 05:14 연결 → 05:25 끊김
        즉 끊김 구간 자체는 8~9분, 사이클 11~12분
Jetson  heartbeat 30초 주기 정상. 4~7분마다 재접속하되 30~80초 내 복구
```

| 기기 | 임계 | 근거 |
|---|---|---|
| Pico | **15분** | 관측된 최대 끊김 구간 9분 + 여유 6분. 5초 주기이므로 **연속 180샘플 결측** = 오해의 여지가 없다 |
| Jetson | **5분** | 관측된 최대 단절 80초 + 여유. 30초 주기이므로 **연속 10회 결측** |

**왜 짧게 잡으면 안 되는가** — 임계를 10분으로 내리면 Pico 의 정상 플래핑 구간(8~9분)에 아슬아슬하게 걸린다. 억제 창(CONNECTIVITY 60분)이 시간당 1건으로 막아 주지만, 그건 **하루 24건의 "끊김" 알림이 실제로는 9분짜리 깜빡임**이라는 뜻이다. 사용자가 하는 행동은 알림 끄기이고, 그러면 정작 암모니아 경보도 못 받는다.

**왜 길게 잡으면 안 되는가** — 60분으로 올리면 이번 27시간 사건은 잡지만 그 사이 수질 경보가 통째로 멈춘 것을 한 시간 동안 모른다. 센서가 죽으면 **수질 감시 전체가 죽는다**는 점에서 15분도 관대한 편이다.

**임계가 억제 창보다 짧다는 점이 중요하다(15분 < 60분).** 상태기계가 이미 사건당 1회로 제한하므로 억제 창은 2차 방어선(상태 유실 시)으로만 작동한다.

**점검 주기 60초** — 임계 15분 대비 감지 지연이 최대 1분(6.7%)이고, 하루 1,440회의 가벼운 조회다. `fixedDelay` 를 쓴다(`fixedRate` 는 틱이 밀리면 몰아서 재실행한다).

---

## 5. 판정 단위 — 기기별로 재고, 알림은 어항 단위로 합친다

**판정은 기기별이다.** 근거 컬럼도 임계도 다르므로 나눠서 잰다.

**알림은 어항 하나에 하나로 합친다.** 이유는 억제기 키 구조 때문이다:

```java
// NotificationDeduplicator.key()
KEY_PREFIX + tankId + ":" + type.name() + ":" + (sensorType == null ? "-" : ...)
```

기기 알림은 `sensorType` 이 `null` 이라 **Pico 와 Jetson 이 같은 키를 공유한다.** 기기별로 따로 보내면 Pico 알림이 나간 직후 Jetson 알림은 60분간 조용히 삼켜진다 — 억제가 아니라 유실이다. 키를 나누려면 `sensorType` 자리에 가짜 값을 넣어야 하는데 그건 FE 계약 필드에 거짓을 싣는 것이다.

합치면 이 문제가 사라지고, 사용자 관점과도 맞는다 — 둘 다 같은 전원·같은 와이파이에 물려 있어 대개 함께 죽고, 사용자가 할 행동은 어느 쪽이든 "기기를 살펴본다" 하나다.

문구는 오프라인인 기기를 나열한다:

```
센서 모듈이 응답하지 않습니다            (Pico 만)
카메라 모듈이 응답하지 않습니다          (Jetson 만)
센서·카메라 모듈이 응답하지 않습니다      (둘 다)
```

**받아들이는 대가** — Pico 가 이미 오프라인인 상태에서 Jetson 이 추가로 죽으면 새 알림이 나가지 않고 기존 문구는 "센서 모듈" 만 말한다. 전이 규칙을 `∅ → 비어있지 않음` 하나로 단순하게 유지하기 위해 감수한다. 집합이 커질 때마다 새 사건으로 치면 `{Pico}` ↔ `{Pico,Jetson}` 사이의 떨림이 그대로 `alert` 행 증식이 된다.

---

## 6. 구조

```
com.smartfishtank.device
  DeviceWatchdogConfig.java            @EnableConfigurationProperties
  DeviceWatchdogProperties.java        prefix "watchdog"
  domain/MonitoredDevice.java          PICO · JETSON
  domain/Liveness.java                 (device, lastSeenAt, offline)
  domain/OfflineState.java             Redis 직렬화 레코드
  repository/DeviceLivenessRepository.java   손으로 쓴 네이티브 쿼리 2개
  service/DeviceLivenessProbe.java     두 소스에서 lastSeen 을 읽어 기기별 판정
  service/OfflineStateStore.java       Redis 상태
  service/DeviceOfflineMessages.java   문구
  service/DeviceOfflineAlerts.java     alert 행 생성 + AlertNotifier 호출
  scheduler/DeviceWatchdogScheduler.java     @Scheduled 진입점
```

**`alert` · `notification` 패키지의 기존 파일은 하나도 수정하지 않는다**(`-189` · `-190` 이 동시 작업 중). 문구도 `AlertMessageFactory` 를 건드리지 않고 `DeviceOfflineMessages` 를 새로 둔다.

### 6.1 상태기계

Redis `tank:{tankId}:liveness` (String, JSON, TTL 7일 · 매 틱 갱신)

```json
{"offline":["PICO"],"since":"2026-08-01T09:12:00Z","alertId":812,"notified":true}
```

```
현재 오프라인 집합이 ∅ 이고 상태도 없음/∅   → 아무것도 하지 않는다
∅ → 비어있지 않음                          → ① alert 행 INSERT ② 상태 저장 ③ 발송
비어있지 않음 → 비어있지 않음                → 아무것도 하지 않는다 (TTL 만 연장)
비어있지 않음 → ∅                          → 복구 처리 (§7) 후 키 삭제
```

**복구 뒤에는 키를 지운다.** 빈 집합을 남겨 두면 "상태 없음" 과 "온라인" 두 표현이 같은 뜻을 갖게 되고, 어느 쪽이 정본인지 코드가 매번 물어야 한다. 상태가 없다 = 온라인 하나로 통일한다.

**감시 대상 어항은 두 집합의 합집합이다** — `device` 테이블에서 나온 Jetson 어항(§6.3) ∪ 설정에 적힌 Pico 어항. 한쪽에만 있는 어항은 그 기기 하나만 판정한다.

**부작용 순서는 `AlertPipeline` 과 같다** — ① 기록 ② 상태 ③ 발송. ③ 이 실패해도 ①② 는 남는다.

**Redis 읽기 실패는 삼키지 않는다.** `JudgeStateStore` 와 같은 이유다 — 직전 상태를 못 읽으면 매 틱이 "최초 발생" 으로 보여 **1분마다 `alert` 행이 하나씩 쌓인다.** 못 읽으면 그 어항의 그 틱을 건너뛰고 WARN 을 남긴다. 오프라인은 지속되는 조건이라 Redis 가 살아나면 다음 틱이 잡는다. (`NotificationDeduplicator` 의 fail-open 과 정반대인 것이 맞다 — 거기서는 억제가 죽어도 경보가 나가야 하고, 여기서는 상태가 죽으면 경보가 폭주한다.)

**쓰기 실패는 삼킨다.** 이미 알림은 나갔고, 상태가 안 남으면 다음 틱에서 같은 전이가 한 번 더 잡혀 행이 하나 중복될 뿐이다.

### 6.2 조회 — 파티션 프루닝을 `measured_at` 없이 해결한다

Pico 의 근거는 `MAX(received_at)` 인데, `sensor_reading` 은 `measured_at` 으로 RANGE 파티션돼 있고 **`received_at` 에는 인덱스가 없다.** 기존 `findLatestPerSensor` 는 `measured_at >= :prunedFrom` 으로 프루닝하지만, 그 트릭은 "기기 시계가 얼마나 어긋났는가" 에 답이 의존한다 — 우리가 절대 기대면 안 되는 값이다.

**해결: `(tank_id, received_at)` 인덱스를 추가한다.**

```sql
ALTER TABLE sensor_reading ADD KEY idx_reading_received (tank_id, received_at);
```

그러면 판정 쿼리가 인덱스 꼬리 한 번으로 끝난다:

```sql
SELECT received_at FROM sensor_reading
 WHERE tank_id = :tankId
 ORDER BY received_at DESC LIMIT 1
```

- **`measured_at` 이 조건에서 완전히 사라진다.** 시계 오차가 판정 경로에 아예 들어오지 못한다.
- 로컬 인덱스라 파티션 4개의 꼬리를 각각 보지만 4회 seek 이라 무시할 수 있다. 프루닝이 필요 없다.
- 인덱스 없이 7일 프루닝으로 `MAX(received_at)` 를 재면 최대 60만 행 스캔을 **분당 1회** 하게 된다. 그게 이 인덱스가 필요한 진짜 이유다.
- 추가만 하는 변경이고 `ALGORITHM=INPLACE` 로 온라인 처리된다. **다만 `sensor_reading` 은 `-228`(롤업)이 읽는 공용 테이블이라 승인이 필요하다(§9).**

Jetson 쪽은 `device` 한 행 조회라 비용이 없다. `idx_device_tank` 가 이미 있다.

```sql
SELECT tank_id, last_seen_at FROM device
 WHERE device_type = 'JETSON' AND status = 'ACTIVE' AND last_seen_at IS NOT NULL
```

**🔴 두 쿼리 모두 `NOW()` · `INTERVAL` 을 쓰지 않는다.** JDBC URL 이 `serverTimezone=Asia/Seoul` 이라 MySQL 서버의 `NOW()`(UTC)와 저장값이 9시간 어긋난다 — `SensorReadingRepository` 상단이 실측으로 못 박아 둔 규칙이다. 기준 시각은 Java 에서 `LocalDateTime.now(ZoneOffset.UTC)` 로 계산해 비교한다.

**리포지토리를 손으로 쓴다.** `SensorReadingRepository` 나 `AlertRepository` 에 메서드를 더하지 않고 `EntityManager` 네이티브 쿼리 클래스를 새로 만든다 — `DeviceHeartbeatRepository` 가 같은 이유로 이미 그렇게 돼 있다("남의 도메인 테이블에 엔티티를 만들지 마라").

### 6.3 어느 어항을 감시하는가 — 오탐의 가장 큰 원인

온보딩(`-221`)이 사용자마다 어항을 만든다. **하드웨어가 한 번도 붙은 적 없는 어항까지 감시하면 신규 사용자 전원에게 "기기 연결 끊김" 이 나간다.** 원칙은 하나다 — **살아 있던 것을 본 적이 있어야 죽었다고 말할 수 있다.**

- **Jetson** — `device` 행이 있고 `status='ACTIVE'` 이며 `last_seen_at IS NOT NULL` 인 어항만. 시드만 되고 heartbeat 를 한 번도 못 받은 행은 제외된다.
- **Pico** — `device` 행 자체가 없으므로 설정으로 지정한다. `watchdog.pico.tanks` (기본 `1`).
  - 근거: `TelemetryService.DEMO_TANK_ID = 1L` 이 하드코딩이다(`TelemetryService.java:37`). telemetry payload 에 어항 식별자가 없고 토픽이 `e205` 고정이라 **실제로 Pico 가 있는 어항은 지금 tank 1 하나뿐**이다. 설정에 적는 것은 거짓이 아니라 사실의 명시다.
  - 이 방식이라 **"7일 넘게 값이 없다" 와 "원래 없다" 가 헷갈리지 않는다.** 지정된 어항에서 `received_at` 이 조회되지 않으면 그냥 오프라인이다. 이번 27시간 사건도, 27일 사건도 똑같이 잡힌다.
  - telemetry 가 진짜 `tankId` 를 싣게 되면 이 설정을 지우고 `device` 테이블 조회로 바꾼다.

---

## 7. 복구 알림 — 판단과 근거

### 결론: **보낸다.** 단, ① 실제로 오프라인 알림이 나간 사건에 대해서만 ② 새 `NotificationType.DEVICE_ONLINE` 으로.

**보내야 하는 이유**

1. **오프라인 알림이 사용자에게 행동을 요구한다.** 문구가 "기기를 살펴보세요" 다. 20분 뒤 스스로 복구됐는데 알려주지 않으면 사용자는 헛걸음을 한다. 이건 추상적인 편의가 아니라 실제 비용이다.
2. **`-190` 이 기기 알림을 "사용자가 끌 수 없는 종류" 로 확정했다.** `PushType.DEVICE_OFFLINE(false)` 이고 `AlertNotifier.findTargetTokens` 가 `!userConfigurable()` 이면 토글을 건 조인 쿼리 대신 기존 쿼리를 쓴다 — **일곱 토글 어디에도 걸리지 않는다.** 즉 우리가 보내는 끊김 알림은 설정과 무관하게 항상 도달한다. 복구도 같은 `PushType` 으로 접히므로 같은 대우를 받는다.
3. **FE 작업이 0이다.** `PushType` javadoc 이 이미 규칙을 못 박아 뒀다 — *"이상/회복 구분은 stage 가 말한다 — NORMAL 이면 복귀, 나머지면 이상"*. `type=DEVICE_OFFLINE` + `stage=NORMAL` 이면 기존 아이콘·기존 분기가 그대로 처리한다. `SENSOR_ABNORMAL`/`SENSOR_RECOVERED` 가 같은 `PushType` 으로 접히는 것과 완전히 같은 구조다.
4. **폭탄이 될 수 없다.** 복구는 **오프라인 알림이 실제로 나간 사건에만** 붙는다. 오프라인 자체가 억제 창으로 시간당 1건 이하이므로 복구도 시간당 1건 이하다. 게다가 임계 15분이 Pico 의 정상 플래핑(8~9분 끊김)을 통째로 걸러내므로, 애초에 오프라인 사건이 자주 생기지 않는다.
5. 팀은 이미 `SENSOR_RECOVERED` 로 "회복도 알릴 가치가 있다" 를 결정했다. 기기만 다르게 다룰 이유가 없다.

> ⚠️ **정직하게 적어 두는 대가** — 복구 알림도 `PushType.DEVICE_OFFLINE` 으로 접히므로 **사용자가 끌 수 없다.** `-190` 의 근거 ②("켰는데 안 보냄 → 알림 체계가 조용히 죽는다")는 끊김 쪽 논리이고 복구에는 그대로 적용되지 않는다 — 복구를 못 받아도 위험하지 않다. 그래도 토글을 새로 만들지 않는 이유는, 그러려면 방금 머지된 `user_notification_setting` 테이블과 FE 계약을 함께 늘려야 하는데 얻는 것이 시간당 1건 이하의 알림 하나를 끄는 권리뿐이기 때문이다. 나중에 불만이 나오면 그때 토글 하나를 추가하면 된다.

**왜 기존 `DEVICE_OFFLINE` 타입을 재사용하지 않는가**

억제기 키가 `(tankId, type, sensorType)` 이라 **같은 타입을 쓰면 오프라인과 복구가 60분 창을 공유한다.** 두 가지 중 하나가 반드시 망가진다.

- 창을 지키면 → 오프라인 12분 뒤의 복구가 **조용히 삼켜진다.** 복구 알림이 사실상 안 나간다.
- `bypassCooldown=true` 로 우회하면 → 복구 발송이 `markDelivered` 로 **창을 60분 뒤로 다시 민다.** 그 뒤 40분 안에 재차 끊기면 오프라인 알림이 막히고, **사용자에게 남은 마지막 메시지가 "복구되었습니다" 인 채로 기기는 죽어 있다.** 침묵보다 나쁘다 — 거짓이다.

`DEVICE_ONLINE` 을 별도 값으로 두면 두 방향이 각자의 60분 창을 갖고, 위 두 문제가 동시에 사라진다.

**보내지 않기로 할 경우의 차선책** — 기존 타입 재사용 + `bypassCooldown=true`. 위의 두 번째 함정을 안고 간다. 승인이 안 나면 이쪽으로 간다.

**보내는 형태**

| | 오프라인 | 복구 |
|---|---|---|
| `NotificationType` | `DEVICE_OFFLINE` | `DEVICE_ONLINE` (신설) |
| `PushType` (FE 계약) | `DEVICE_OFFLINE` | `DEVICE_OFFLINE` (같은 값) |
| `alert.alert_type` | `DEVICE` | `DEVICE` |
| `severity` | `WARNING` | `INFO` |
| `stage` | `CAUTION` | `NORMAL` |
| `sensor_type` · `direction` · `measured_value` · `measured_at` | 전부 `NULL` | 전부 `NULL` |
| `bypassCooldown` | `false` | `false` |

`measured_value` 가 `NULL` 인 것은 `V20260801_1` 주석이 이미 예상해 둔 경우다 — *"기기 연결 끊김(DEVICE_OFFLINE) — 애초에 측정값이 없다"*.

**`alert` 행은 사건당 최대 2행**(끊김 1 + 복구 1)이다. 지속 알림도 재알림도 하지 않는다 — 기기 오프라인은 값이 악화되는 종류의 사건이 아니라서, `AlertPipeline` 의 지속 알림 개념이 적용되지 않는다.

---

## 8. 스키마 확인 — 마이그레이션이 필요 없는 부분

`alert.alert_type` 에 `DEVICE` 가 **이미 있다.** 확인 경로:

```
V1__init.sql        ENUM('WATER_QUALITY','LEAK','SENSOR','DEVICE','BEHAVIOR')
V20260730_1         ENUM('WATER_QUALITY','LEAK','SENSOR','DEVICE')             BEHAVIOR 제거
V20260801_1         ENUM('WATER_QUALITY','LEAK','SENSOR','DEVICE','FEEDING')   FEEDING 추가
```

Java `AlertType` 에도 `DEVICE` 가 있다(`AlertType.java:41`). `stage` · `direction` · `measured_value` · `measured_at` 컬럼도 `V20260801_1` 로 이미 들어와 있다. **`alert` 관련 마이그레이션은 0건이다.**

필요한 마이그레이션은 §6.2 의 인덱스 하나뿐이다.

---

## 9. 승인 요청 — 공용 파일 3건 + 마이그레이션 1건

전부 **추가만 하는(additive) 변경**이고 기존 동작을 바꾸지 않는다. 그래도 `-189` · `-190` 이 같은 패키지에서 작업 중이라 먼저 보고한다.

### ① `alert/domain/Alert.java` — **오프라인만 만들어도 필수**

생성자가 `private` 이고 팩터리가 `waterQuality()` 하나뿐이라 `AlertType.DEVICE` 행을 만들 방법이 없다.

```java
/** 기기 연결 사건. 센서·방향·측정값이 모두 없다. */
public static Alert device(Long tankId, Severity severity, Stage stage,
                           String message, LocalDateTime triggeredAt) {
    return new Alert(tankId, AlertType.DEVICE, null, severity, stage, null,
                     message, triggeredAt, null, null);
}
```

6줄 추가. 기존 필드·생성자·`waterQuality()` 는 건드리지 않는다.

*대안(승인이 안 날 경우)* — `DeviceHeartbeatRepository` 처럼 네이티브 `INSERT` 를 직접 쓴다. 같은 테이블에 JPA 엔티티와 손 SQL 이 공존하게 되고 컬럼 지식이 두 곳으로 갈라지므로 **권하지 않는다.**

### ② `notification/entity/NotificationType.java` — 복구 알림을 채택할 때만

```java
/** 기기 연결 복구 */
DEVICE_ONLINE(DedupProfile.CONNECTIVITY),
```

값 1개 추가. **DB ENUM 이 아니라 Java 전용 enum 이라 마이그레이션이 필요 없다**(`alert_type` 은 별개 축이고 거기엔 `DEVICE` 가 이미 있다).

### ③ `notification/entity/PushType.java` — ② 와 세트, 선택 불가

`PushType.of` 의 `switch` 가 enum 전수(exhaustive)라 ②를 넣는 순간 **컴파일이 깨진다.** 한 줄을 반드시 함께 넣어야 한다.

```java
case DEVICE_OFFLINE, DEVICE_ONLINE -> DEVICE_OFFLINE;
```

`FEEDING_DONE, FEEDING_FAILED -> FEEDING` 과 같은 형태다. **`PushType` enum 자체(FE 계약값 목록)는 바뀌지 않는다.**

### ⑤ `alert/service/AlertTitleResolver.java` — ②③(복구 알림)을 채택할 때만

`-189` 가 만든 파일이다. `resolve` 의 분기 순서 때문에 **기기 알림이 {@code stage} 를 보지 못한다.**

```java
if (sensorType == null) {
    return typeOnlyTitle(alertType);      // ← DEVICE 는 여기서 끝난다
}
if (stage == Stage.NORMAL) { ... }        // ← 여기까지 오지 못한다
```

기기 알림은 `sensorType` 이 `null` 이라(센서가 없으니 맞는 값이다) 첫 줄에서 빠져나간다.
그래서 복구 행(`stage=NORMAL`)의 목록 제목이 끊김과 <b>똑같이</b> "기기 연결을 확인해 주세요" 가 되어
<b>본문("다시 연결되었습니다")과 반대말을 한다.</b> 방금 돌아온 기기를 확인하러 가라고 시킨다.

`-189` 의 잘못이 아니다 — 그쪽 주석이 *"센서가 없는 알림은 지금 생성 주체가 없다"* 고 정확히 적어 뒀고,
이 티켓이 그 생성 주체가 되면서 드러나는 것이다. 고치는 방법은 `typeOnlyTitle` 에 `stage` 를 넘기는 것이다.

```java
case DEVICE -> stage == Stage.NORMAL ? "기기 연결이 복구되었습니다" : "기기 연결을 확인해 주세요";
```

**복구 알림을 보내지 않기로 하면 이 항목은 사라진다** — `DEVICE` 행이 끊김 하나뿐이라 현재 코드가 정확하다.

### ④ 마이그레이션 — `sensor_reading` 인덱스 (§6.2)

```sql
ALTER TABLE sensor_reading ADD KEY idx_reading_received (tank_id, received_at);
```

- **파일명 `V20260802_230__sensor_reading_received_at_index.sql`** — 2026-08-02 관제탑 규칙 `V<날짜>_<티켓번호>__<설명>`. 티켓 번호는 세상에 하나뿐이라 순번 충돌이 구조적으로 불가능하다. (이전 초안의 `V20260801_2` 는 폐기. **파일을 만든 적이 없어 이름만 고치면 되고, 어느 DB 에도 적용된 적 없다.**)
- ⚠️ **소유권 확인 필요** — 관제탑 공지의 예시가 이 마이그레이션을 `V20260802_228__sensor_reading_received_at_index` 로, 즉 **`-228` 소유로** 적었다. 아래 §9④-1 참조.
- `sensor_reading` 은 `-228`(롤업 배치)이 읽는 공용 테이블이다. **같은 테이블을 동시에 `ALTER` 하지 않는다**는 Flyway 규칙 ①에 해당하므로 `-228` 이 이 테이블에 DDL 을 계획 중인지 확인이 필요하다.
- 추가(ADD)라 규칙 ②("더하기는 먼저 흘려보낸다")에 부합한다.

---

## 10. 설계 검증 — 함정과 방어

| # | 함정 | 이 설계의 방어 |
|---|---|---|
| 1 | `measured_at` 으로 나이를 재면 -9시간이라 영원히 신선 | 판정·조회·프루닝 어디에도 쓰지 않는다. 인덱스로 `received_at` 직접 조회 (§6.2) |
| 2 | `NOW()`/`INTERVAL` 은 `serverTimezone=Asia/Seoul` 때문에 9시간 어긋난다 | 기준 시각을 Java 에서 계산해 바인딩. 네이티브 SQL 에 시간 함수 0개 |
| 3 | 하드웨어가 없는 신규 어항에 오탐 | 살아 있던 것을 본 어항만 감시 (§6.3) |
| 4 | Pico·Jetson 이 억제기 키를 공유해 한쪽이 삼켜짐 | 어항 단위로 합쳐 알림 1건 (§5) |
| 5 | 매 틱 `alert` 행 생성 → 하루 1,440행 | 전이에서만 INSERT. 사건당 최대 2행 (§6.1, §7) |
| 6 | Redis 를 못 읽으면 매 틱이 "최초 발생" | 읽기 실패는 삼키지 않고 그 틱을 건너뛴다 (§6.1) |
| 7 | `@Scheduled` 기본 스케줄러가 단일 스레드 → `-228` 배치가 우리를 막는다 | `TaskScheduler` 풀 명시 (§3) |
| 8 | 예외가 새면 `fixedDelay` 작업이 영구 정지 | 어항 단위 `try` + `ErrorHandler` 는 로깅만 |
| 9 | `alert.stage` 는 `NOT NULL` 인데 `DEFAULT` 가 없다 | `CAUTION`/`NORMAL` 을 항상 채운다 (§7 표) |
| 10 | `PushType.of` 가 `null` 을 돌려주면 `data.type` 키가 통째로 빠진다 | `DEVICE_OFFLINE`/`DEVICE_ONLINE` 둘 다 `switch` 에서 값을 돌려주는 것을 테스트로 고정 |
| 11 | 스케줄러가 부팅 직후 돌아 MQTT 연결 전에 오탐 | `watchdog.warmup` 기본 2분 (`initialDelayString`) |

### 알려진 한계 (고치지 않고 기록한다)

- **retained telemetry 가 죽은 Pico 를 되살려 보이게 한다.** `TelemetryService.handle` 은 `retained` 여부와 무관하게 `received_at = now` 를 찍는다(`TelemetryService.java:90`). 앱을 재시작하면 브로커에 남아 있던 retained 메시지가 배달되며 `received_at` 이 갱신되므로, **죽은 기기가 재시작 직후 최대 15분간 살아 있는 것으로 보인다.** 재시작 1회당 1건이고 감지가 15분 늦어질 뿐이라 감수한다. 근본 해결은 retained 재생분을 저장에서 제외하거나 플래그를 남기는 것인데 `TelemetryService` 는 이 티켓 범위 밖이다.
- **Jetson 의 `last_seen_at` 은 Jetson 자기 시계다.** 서버가 찍는 값이 아니라서 Jetson 시계가 미래로 밀리면 영원히 살아 있다고 나온다. 2026-07-30 실측으로 정확한 UTC 임이 확인됐고, 서버 시각으로 바꾸려면 `HeartbeatService` 를 고쳐야 해서 지금은 위험만 기록한다. Pico 쪽은 애초에 서버 시각이라 이 문제가 없다.
- **인스턴스 2대 이상이면 알림이 2배가 된다.** ShedLock 미도입 (§3).

---

## 10-B. 설계 검증 기록 (2026-08-01 실행)

| 검증 | 방법 | 결과 |
|---|---|---|
| develop 에 스케줄러 인프라가 정말 없는가 | `grep -rn "Scheduled\|EnableScheduling\|TaskScheduler" backend/src` | **0건.** 이 티켓이 세운다 |
| Pico 가 `device` 테이블에 있는가 | `grep "INSERT INTO device" *.sql` | **1건뿐, `JETSON`.** Pico 는 없다 → `last_seen_at` 사용 불가 확정 |
| `alert_type` 에 `DEVICE` 가 있는가 | V1 → V20260730_1 → V20260801_1 추적 | **있다.** 마이그레이션 불필요 |
| `received_at` 인덱스가 있는가 | V1 의 `sensor_reading` DDL | **없다**(PK `(id, measured_at)`, UNIQUE `(tank_id, sensor_type, measured_at)`) → §9④ 필요 |
| `PushType.of` 에 `default` 가 있는가 | `PushType.java:91-100` | **없다(exhaustive).** `NotificationType` 값 추가 시 컴파일이 깨진다 → §9②③ 은 세트 |
| Pico 의 LWT(`status/connection`)가 곧 생기는가 | `origin/hw-fix/S15P11E205-217-mqtt-timeout-liveness` 확인 | **아니다.** `mqtt_client.py` 에 LWT *배선*은 들어왔지만 `will_topic` 을 설정하는 코드가 없고 `topics.py` 에 연결상태 토픽 자체가 없다. **폴링 설계가 여전히 유일한 수단이다** |
| 마이그레이션 번호 충돌 | 전 원격 브랜치의 migration 디렉터리 나열 | 원격에는 없었다. **2026-08-02 관제탑이 `V<날짜>_<티켓번호>__<설명>` 규칙으로 통일해 이 검증 자체가 불필요해졌다** — 번호가 티켓에 묶여 충돌이 구조적으로 불가능하다 |
| 이름을 바꿔야 할 파일이 있는가 | `git status --porcelain \| grep .sql` | **없다.** `.sql` 을 만든 적이 없고 어느 DB 에도 적용된 적 없다. 설계서의 제안 이름만 갱신했다 |
| **`-190` 이 `DEVICE_OFFLINE` 을 걸러버리는가** | `origin/develop` 의 `PushType` · `AlertNotifier` 직접 확인 | **아니다 — 올바르게 구현됐다.** `DEVICE_OFFLINE(false)` 이고 `findTargetTokens` 가 `!userConfigurable()` 에서 토글 조인 없는 기존 쿼리를 쓴다. `user_notification_setting` 의 7컬럼(`low_water_refill`·`temperature`·`salinity`·`ph`·`ammonia`·`feeding`·`behavior`)에 기기 항목이 아예 없다. **버그 없음** |
| `AlertNotifier` 공개 시그니처가 바뀌었는가 | `origin/develop` 의 메서드 선언 확인 | **안 바뀌었다.** `notifyTankMembers(AlertNotification)` · `notifyTankMembers(AlertNotification, boolean)` 그대로. 바뀐 것은 private 내부(`payload(n, pushType)` · `findTargetTokens` 신설)뿐이라 우리 호출부는 영향 없다 |
| 리베이스 후에도 빌드가 서는가 | `d430b46` 로 fast-forward 후 `compileJava`·`compileTestJava` | **통과.** 로컬 커밋 0개라 리베이스가 아니라 FF 였고, 내 파일은 전부 새 디렉터리(`common/scheduling/`·`device/`)라 `-190` 이 추가한 경로와 겹치지 않았다 |
| 기준 커밋이 깨끗한가 | `./gradlew compileJava` | 통과(EXIT 0) |

**범위 밖 관찰 1건** — `hw-fix/-217` 의 `topics.py` 가 우리 `MqttTopics` 계약과 어긋난다(`ROOT + "/device/cooler"` vs `commands/device/cooler`, `control/config` vs `config/runtime`). ACL 위반은 조용히 버려지므로 이대로 머지되면 **아무 증상 없이 제어가 먹지 않는다.** 이 티켓 범위 밖이라 손대지 않고 보고만 한다.

---

## 11. 테스트 계획

핵심 로직은 DB·Redis 없이 검증 가능하게 설계했다 — 판정 함수가 `Instant now` 를 인자로 받고 상태 저장소는 인터페이스로 주입된다.

| 대상 | 검증 |
|---|---|
| `DeviceLivenessProbe` | 나이 < 임계 → 온라인 / ≥ 임계 → 오프라인 / `lastSeen` 없음 → 오프라인 / 기기별 임계가 각각 적용된다 |
| | **음수 나이(시계가 미래)가 오프라인으로 뒤집히지 않는다** — 회귀 방지 |
| 상태기계 | ∅→{P} 발송 1회 / {P}→{P} 무발송·무INSERT / {P}→∅ 복구 1회 / ∅→∅ 무동작 / {P}→{P,J} 무동작(§5 대가) |
| | 오프라인 알림이 **안 나간** 사건은 복구도 안 나간다 |
| `OfflineStateStore` | 왕복 직렬화 / 읽기 실패는 던진다 / 쓰기 실패는 삼킨다 |
| `DeviceOfflineMessages` | 세 조합 문구 / 255자 초과 없음 |
| `DeviceOfflineAlerts` | `alert_type=DEVICE` · `stage` 비어있지 않음 · `sensorType`/`direction`/`measuredValue` 가 `null` |
| `PushType` | `of(DEVICE_ONLINE, null) == DEVICE_OFFLINE` (채택 시) |
| `SchedulingConfig` | `TaskScheduler` 빈이 뜨고 풀 크기가 설정대로다 |
| 실동작 | `sensor_reading.received_at` 을 과거로 심고 틱을 강제 실행 → `alert` 1행 + 발송 1회. Testcontainers MySQL |

`@DisplayName` 은 한국어, 식별자는 영어.

### 🔴 실행 규칙 (2026-08-02 관제탑 메모리 공지)

랩탑 총 메모리 5.8GB · 여유 1.8GB · 8세션 동시 · MySQL/Redis/MQTT 컨테이너와 Gradle 데몬 2개가 이미 상주 중이다.

- **`gradlew test` · `bootRun` 은 실행 전에 반드시 관제탑에 먼저 알린다.** Testcontainers 가 자기 몫의 MySQL·Redis 를 새로 띄우므로 세션이 겹치면 랩탑이 멎는다.
- 컴파일 확인은 **`compileJava` · `compileTestJava`** 로 한다(컨테이너 없음).
- 부분 검증은 **`test --tests <클래스>`** 로 좁힌다. 전체 테스트는 마지막 한 번만.
- 위 표에서 **컨테이너가 필요한 것은 마지막 「실동작」 행 하나뿐**이다. 나머지는 전부 순수 단위 테스트로 설계했다(판정 함수가 `Instant now` 를 인자로 받고 상태 저장소는 주입된다). 승인 대기 중에도 대부분을 컨테이너 없이 검증할 수 있다.
- **MQTT 발행 테스트를 하지 않는다.** 로컬 브로커는 1883 포트 하나를 8세션이 공유해 발행이 다른 세션에 보인다(`-195`·`-231`·`-232` 주의). 이 티켓은 **MQTT 를 구독도 발행도 하지 않으므로** 애초에 브로커가 필요 없다 — 근거는 DB 두 컬럼뿐이다.

---

## 12. 설정 요약

전부 **`application.yml` 을 건드리지 않고** `@ConfigurationProperties` + `@DefaultValue` 로 둔다. `AlertProperties` 가 같은 이유(`-42` 소유 공용 파일 · 리베이스 충돌 최다)로 이미 그렇게 하고 있다. 환경변수만으로 재배포 없이 조정된다. **속성 이름에 하이픈을 넣지 않는다** — relaxed binding 이 하이픈을 지워버려 환경변수 이름이 읽기 어려워진다(`ALERT_MARGIN_TEMPERATURE` 가 깔끔한 이유).

| 키 | 기본값 | 환경변수 |
|---|---|---|
| `scheduling.poolsize` | 3 | `SCHEDULING_POOLSIZE` |
| `watchdog.enabled` | true | `WATCHDOG_ENABLED` |
| `watchdog.interval` | 60s | `WATCHDOG_INTERVAL` |
| `watchdog.warmup` | 2m | `WATCHDOG_WARMUP` |
| `watchdog.recovery` | true | `WATCHDOG_RECOVERY` |
| `watchdog.pico.threshold` | 15m | `WATCHDOG_PICO_THRESHOLD` |
| `watchdog.pico.tanks` | 1 | `WATCHDOG_PICO_TANKS` |
| `watchdog.jetson.threshold` | 5m | `WATCHDOG_JETSON_THRESHOLD` |

`watchdog.recovery=false` 로 복구 알림만 끌 수 있게 둔다 — §9 ②③ 승인이 늦어져도 오프라인 감지는 먼저 배포할 수 있다.

로컬 개발에서 `mqtt.enabled=false` 면 아무것도 수신되지 않아 전부 오프라인으로 보인다. `WATCHDOG_ENABLED=false` 를 안내한다(`fcm.enabled` 기본이 false 라 푸시는 어차피 안 나가지만 `alert` 행은 쌓인다).
