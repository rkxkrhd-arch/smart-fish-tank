# S15P11E205-232 — 염분 산출 설계

브랜치 `be-feature/S15P11E205-232-salinity` · 기준 `origin/develop` d0308bc · 작성 2026-08-02

---

## 세 줄 요약 (멈출 때마다 갱신)

- **한 것** — 설계 확정 + 설계 검증(반박 8건 중 4건이 설계를 바꿈). **1단계 순수 계산 코어 구현 완료** — `TankLevelState`·`WaterLevelGeometry`·`SalinityUnits`·`SalinityCalculator` 4개와 픽스처 테스트 3개. `compileTestJava` exit 0. 관제탑 공지 5건(임계값 정본=BE / 마이그레이션 파일명 / 랩탑 자원 / develop d430b46 / runtest.sh 락) 반영.
- **다음 할 것** — 승인 대기 중. 2단계부터는 결정필요 항목과 공용 파일에 걸린다: ② baseline 조회·기본값(D-1) → ③ `SensorType` 확장·판정 연결(공용 5파일 10줄) → ④ Flyway 시드.
- **막힌 것** — (a) HW 접점 높이 미회신 → `WaterLevelGeometry` 상수 3개가 임시값, (b) baseline 이 `myTankId` 에 저장되는데 센서값은 `tank_id=1` 로 들어와 현재 구조로는 산출 0건 (V-1), (c) 결정필요 6건 미승인.

**구현 진척** — 1단계만 끝났다. 여기까지는 **어떤 결정으로도 바뀌지 않는 부분**이라 승인 전에 먼저 썼다. 신규 파일뿐이고 공용 파일은 한 줄도 건드리지 않았다.

| 단계 | 상태 |
|---|---|
| ① 순수 계산 코어 + 픽스처 테스트 | ✅ 완료 · 28건 통과 |
| ①-b `TelemetryMapper` 진리표 정정 (V-2) | ✅ 완료 — 소유권 배정으로 내 파일이 됐다 |
| ② baseline 조회 · 기본값 폴백 | ⬜ 미착수 |
| ③ `SensorType` 확장 · 판정 연결 | ⬜ 미착수 |
| ④ `tank_setting` 시드 | 🔁 **229 로 이관** — 소유권이 229(어항설정)에 있다 |
| ⑤ MQTT 발행기 (§12) | ⬜ 미착수 · 우선순위 낮음 |

**⚠️ 아직 SALINITY 행은 한 건도 만들어지지 않는다.** ②③ 이 남아 있다. 지금 있는 것은 "값을 만들 줄 아는 코어" 와 "수위 해석 버그 수정" 이다.

**전체 테스트** — 클래스 25 · 테스트 300 · 실패 0 · 에러 0 (2026-08-02 12:08, `/tmp/e205/runtest.sh` 전체 실행). 분기점 d0308bc 의 272건/22클래스 + 이번 28건/3클래스 = 300건/25클래스로 정확히 맞는다.

표기 규칙 — **[확인]** 파일을 직접 열어 행 번호까지 대조함 · **[추정]** 근거는 있으나 미검증 · **[결정필요]** 관제탑/사람 판단 필요.

---

## 1. 문제

FE 화면과 알림 계약에 염분이 있는데 어항에 염분 센서가 없다. `sensor_reading` 의 `SALINITY` 행은 0건이고 그 행을 만드는 코드가 백엔드에 없다.

- **[확인]** `sensor/entity/SensorType.java` 는 5값이고 `SALINITY` 가 **없다**. 대신 `FRESHWATER_LEVEL` 이 있다.
- **[확인]** `V2__freshwater_level_and_demo_seed.sql` 주석 §1 — "SALINITY 는 계약상 안 쓰기로 했지만 V1 에 있으므로 그대로 둔다". 이 티켓이 그 결정을 뒤집는다.
- **[확인]** `sensor/dto/TelemetryPayload.java:29-36` — payload 에 염도 필드가 없다.
- **[확인]** `alert/service/SensorJudge.java:32` — "(SALINITY) 제외 — 도감엔 범위가 있으나 센서가 없다".
- **[확인]** `mobile/app/(tabs)/home.tsx:72-73,104-112` — 염분 카드가 `"1.023" SG` 하드코딩이고 `status: "danger"` 도 하드코딩이다.

반대로 **알림 쪽은 이미 전부 배선돼 있다.** 없는 것은 값의 생산자뿐이다.

- **[확인]** `notification/entity/SensorType.java:35` — `SALINITY("염도", "염도가", "psu", 1)`
- **[확인]** `notification/entity/PushType.java:81-88` — `case SALINITY -> SALINITY`
- **[확인]** `notification/service/AlertMessageFactory.java:179-187` — `case SALINITY -> above ? "담수를 보충해 주세요" : "염분을 보충해 주세요"` (물리 방향도 맞다)
- **[확인]** `V1__init.sql:132,150,161,172` 및 `alert.sensor_type` — 5개 테이블 ENUM 에 `SALINITY` 가 이미 있다.
- **[확인]** (2026-08-02 `origin/develop` d430b46) `PushType.java:41` — `SALINITY(true)`. 190 이 염도를 **사용자 토글 대상**으로 승격했고, 설정 키 목록(`lowWaterRefill·temperature·salinity·ph·ammonia·feeding·behavior`)에 염도가 이미 들어 있다.

### 1.1 발송 필터 (190 머지로 새로 생긴 관문)

**[확인]** `AlertNotifier.java:161-163` — 토글 대상 알림은 `findFcmTokensByTankIdAndPushType(tankId, pushType.name())` 로 **발송 직전에 한 번 더 걸러진다.**

이 티켓이 추가로 할 일은 없다. `PushType.SALINITY` 도 `user_notification_setting.salinity` 도 이미 있고, 설정 행이 없는 사용자는 "전부 켜짐" 으로 보고 발송하기 때문에(190 커밋 메시지) 데모는 안전하다. 다만 **염도 알림이 안 나올 때 의심할 지점이 하나 늘었다** — `sensor_reading` 에 행이 없는 것인지, 판정이 안 된 것인지, 설정에서 꺼진 것인지 세 갈래다.

---

## 2. 원리와 산출식

증발 보존이다. 물이 증발해도 소금은 남는다.

```
S0 × V0 = S1 × V1        →        S1 = S0 × V0 / V1
```

**단면적이 소거된다.** 수조 단면적을 균일하다고 보면 `V = A × h` 이므로

```
S1 = S0 × h0 / h1
```

수조 용량(리터)도, 단면적도 필요 없다. **필요한 것은 높이 비뿐이다.**

- **[추정]** 균일 단면 가정. 원통·직육면체면 성립하고, 아래가 좁아지는 형상이면 깨진다. `tank.tank_size` 가 `CUBE_30`·`JA2_*` 같은 정형 규격이라(**[확인]** `V1__init.sql:25`) 균일 단면으로 봐도 무리가 없다.
- 이 소거 덕분에 `tank.volume_liter`(**[확인]** `V1__init.sql:26`, 온보딩이 채운다 — `OnboardingService.java:73`)는 이 계산에 **쓰지 않는다.** 쓰면 불필요한 오차원이 하나 늘 뿐이다.

---

## 3. 정밀도의 한계 — 염도는 연속값이 아니라 3단 계단이다

### 3.1 어느 접점이 위인가 (짐작하지 않고 소스로 확인)

**[확인]** `smartFishTank_HW/config.py:25-27`

```
PIN_LEVEL_TANK_NORMAL   = 8   # GP8
PIN_LEVEL_TANK_ABNORMAL = 9   # GP9
```

**[확인]** `smartFishTank_HW/docs/pico-pinmap.md:22-24`

| 물리 핀 | GPIO | 용도 |
|---|---|---|
| 11번 | GP8 | 정상 수위 감지 |
| 12번 | GP9 | **비정상·과수위** 감지 |

**[확인]** `smartFishTank_HW/auto_control.py:344-356` — 펌웨어의 실제 동작이 결정적이다.

```python
if (tank_normal is None or tank_abnormal is None or tank_normal is False):
    self._clear_water_level(); return
if tank_abnormal is True:
    self.counters["waterHigh"] += 1
    ... self.requests["waterPump"]["waterLevel"] = True   # 배수 펌프
```

`tankNormal` 이 **참일 때만** `tankAbnormal` 참을 과수위로 인정하고 배수 펌프를 돌린다. 즉 **`tankAbnormal` 접점이 `tankNormal` 접점보다 위**에 있다. 아래가 잠긴 상태에서 위까지 잠겨야 넘침이다.

> 🔧 **관제탑 지시의 한 부분을 정정한다.** "둘 다 잠김이 정상 구간" 이 아니다. 위 접점(`tankAbnormal`)은 정상 수위선 **위**에 달린 과수위 접점이라, 둘 다 잠기면 **과수위**다. 다만 지시의 핵심인 "상태는 셋뿐이고, 위가 잠겼는데 아래가 노출된 조합은 물리적으로 불가능하다" 는 **그대로 성립한다.** 오히려 이 배치가 염도 산출에 유리하다 — 세 상태가 기준선 아래로만 늘어서지 않고 기준선을 **가운데 두고 위아래로** 벌어지기 때문이다.

### 3.2 관측 가능한 상태

| tankNormal(아래) | tankAbnormal(위) | 물리 상태 | 부피 | 염도 |
|---|---|---|---|---|
| true | true | 과수위 (위 접점까지 잠김) | 가장 큼 | 가장 낮음 |
| true | false | 정상 (두 접점 사이) | 중간 | 기준 |
| false | false | 저수위 (아래 접점도 노출) | 가장 작음 | 가장 높음 |
| **false** | **true** | **불가능** — 위는 잠겼는데 아래가 노출 | — | **센서 고장** |

### 3.3 대표 높이와 오차 방향

상태는 구간이고 염도는 점이라 대표값을 골라야 한다. **세 상태 중 양쪽이 막힌 것은 하나뿐이다.**

| 상태 | 수위 범위 | 대표 높이 | 추정치의 성격 |
|---|---|---|---|
| 과수위 | `h ≥ H_UPPER` | `H_UPPER` | **상한** — 실제 염도는 이보다 낮거나 같다 |
| 정상 | `H_LOWER ≤ h < H_UPPER` | `(H_LOWER+H_UPPER)/2` | 양쪽 유계 — 유일하게 진짜 점추정 |
| 저수위 | `h < H_LOWER` | `H_LOWER` | **하한** — 실제 염도는 이보다 높거나 같다 |

오차의 **방향을 알고 있다는 점**이 중요하다. 저수위에서 우리 값은 항상 실제보다 낮으므로, 저수위가 위험 판정을 내면 그건 확실히 위험이다(과소 추정인데도 걸렸으므로). 반대로 저수위인데 정상 판정이 나오면 그건 "정상"이 아니라 "모른다"에 가깝다. 이 비대칭을 코드 주석에 남긴다.

---

## 4. 5단계 밴드 vs 3구간 — 결론

### 4.1 "5단계 밴드" 의 정체

**[확인]** `alert/domain/ThresholdBand.java:9-13,42-50` — 이미 존재하는 계약이다.

```
       warnMin      normalMin        normalMax      warnMax
  ────────┼─────────────┼════════════════┼─────────────┼────────
  위험    │    주의     │      정상      │    주의     │   위험
```

`classify()` 가 3등급(NORMAL/WARNING/CRITICAL)을 주고 `directionOf()`(:58-60)가 ABOVE/BELOW 를 붙여 **5구간**이 된다. 수온·pH 가 지금 이 계약으로 돌고 있다.

### 4.2 결론 — **밴드 계약을 바꾸지 않는다**

염도는 3값만 가지므로 **어떤 baseline 에서도 5개 중 최대 3개까지만 점등된다.** 그러나 이것은 계약 위반이 아니라 **희소 도달(sparse reachability)** 이다.

세 안을 비교했다.

| 안 | 내용 | 판정 |
|---|---|---|
| **A. 5밴드 유지 (채택)** | 공용 판정 코드 0줄 변경. 도달 가능 밴드만 문서화 | ✅ |
| B. 염도만 3밴드로 축소 | `ThresholdBand`·`WaterGrade`·FE 동시 변경 | ❌ 공용 파일 대공사 + 동시 진행 6티켓과 충돌 |
| C. 구간(min/max)을 payload 에 추가 | FE 계약 확장 | ❌ 이번 범위 밖. 필요하면 별도 티켓 |

**A 를 고르는 이유가 하나 더 있다.** 관제탑 공지대로 임계값 정본은 백엔드이고 FE 가 맞춘다. 밴드 구조까지 백엔드가 정본이면 FE 는 수온·pH 와 **똑같은 렌더링 코드**로 염도를 그릴 수 있다. 염도만 다른 밴드 수를 주면 그 재사용이 깨진다.

FE 에 전달할 사실: **염도는 5밴드 계약을 쓰지만 접점이 2개뿐이라 실제로는 3개 값만 나온다. 나머지 2밴드가 영영 안 켜지는 것은 버그가 아니다.**

### 4.3 하지 않을 것 — 보간

시간에 따라 증발률을 가정해 상태 사이를 부드럽게 잇고 싶은 유혹이 생긴다. **하지 않는다.** 증발률을 관측한 적이 없고, 보간하면 관측하지 않은 값을 관측한 것처럼 저장하게 된다. 계단은 계단으로 둔다.

---

## 5. 단위 — SG / ppt / psu 세 갈래

### 5.1 현황 (전부 확인)

| 위치 | 단위 | 근거 |
|---|---|---|
| 온보딩 입력 → `tank_setting.baseline_salinity` | **SG** (1.023) | `OnboardingCreateRequest.java:18-29` — `@DecimalMin("1.0") @DecimalMax("1.1")`, 주석 "비중(SG). 예: 1.023" |
| `marine_species.salinity_min/max` | **ppt** | `V1__init.sql:285-286` `DECIMAL(5,2)` + `V3__seed_marine_species.sql:12-15` |
| 푸시 payload 표시 단위 | **psu** (소수 1자리) | `notification/entity/SensorType.java:35` |
| FE 대시보드 | **SG** | `mobile/app/(tabs)/home.tsx:108-110` |

### 5.2 환산 근거

**[확인]** `V3__seed_marine_species.sql:14` — "25C 기준: SG 1.020 = 26.60 ppt, 1.025 = 33.20 ppt".

이 두 점을 잇는 직선을 정본으로 삼는다.

```
ppt = 26.60 + (SG - 1.020) × 1320
SG  = 1.020 + (ppt - 26.60) / 1320          (1320 = 6.60 / 0.005)
```

검산: SG 1.023 → 30.56 ppt. 온보딩 기본값이 해수어항 상식 범위에 든다.

- **[추정]** 이 구간 밖 외삽. 1.020~1.025 안에서는 선형이 충분히 정확하고, 밖에서도 우리 목적(밴드 판정)에는 무해하다. 온도 보정은 하지 않는다 — 25 ℃ 고정이고 도감 기준도 25 ℃ 다.

### 5.3 결정 — **내부는 ppt, 표시만 SG**

`sensor_reading.value` 에 **ppt** 를 넣고 `unit='ppt'` 로 저장한다. 이유 셋:

1. **판정이 성립한다.** 밴드는 `marine_species` 에서 오고 그건 ppt 다. SG 로 저장하면 값 1.023 을 밴드 26.60~33.20 과 비교하게 되어 **영원히 CRITICAL_BELOW** 다. 이게 가장 큰 함정이다.
2. **푸시 문장이 맞는다.** `AlertMessageFactory` 가 `notification SensorType` 의 `unitSymbol="psu"`, `scale=1` 로 문장을 만든다(**[확인]** `AlertMessageFactory.java:196-200`). psu ≈ ppt 라 "권장 26.6psu 이상" 이 그대로 읽힌다. SG 를 넣으면 `scale=1` 이 1.023 을 **"1.0"** 으로 반올림해 값이 문장에서 소멸한다.
3. **정밀도 여유.** `DECIMAL(10,4)` 에서 ppt 는 26.6000 처럼 유효숫자가 넉넉하다. SG 는 1.020~1.025 전 구간이 50 ULP 안에 들어 반올림 사고가 나기 쉽다.

FE 가 요구한 SG 변환은 **조회 응답 경계에서** 한다. 다만 그 경계(`SensorQueryService`)는 189/190 이 잡고 있는 공용 파일이라 **이번 범위에서 제외**하고, 산출·저장·판정까지만 한다. → §8 결정필요.

---

## 6. 저장 위치 — 두 안 비교

### 안 1. `sensor_reading` 에 SALINITY 행으로 쓴다 ✅ 채택

### 안 2. 판정 시점에만 계산하고 저장하지 않는다 ❌

| 기준 | 안 1 (저장) | 안 2 (판정 시 계산) |
|---|---|---|
| FE 이력 그래프 (FE-FR-004) | ✅ `GET /sensors/history?sensorType=SALINITY` 가 그대로 동작 | ❌ 조회할 행이 없다 |
| FE 최근 염도 (FE-FR-001) | ✅ 최신 행 | ❌ 별도 경로 필요 |
| 롤업 | ✅ `sensor_reading_1m/1h/1d` ENUM 에 SALINITY 가 이미 있다 | ❌ 불가 |
| 알림 판정 | ✅ `AlertPipeline` 이 `List<SensorReading>` 을 받으므로 행이 곧 입력 | △ 별도 주입 경로 |
| 저장 비용 | 5초 주기 × 1행 | 0 |
| 계단값 반복 저장 | 값이 안 변해도 계속 쌓임 | — |

**[확인]** 이력 조회 계약이 이미 `sensor_reading` 을 전제한다 — `docs/api-spec/endpoint-draft.md:99` "염도 이력 조회는 별도 엔드포인트 없이 `GET /sensors/history?sensorType=SALINITY` 로 조회". 안 2 는 이 계약을 만족할 수 없다.

계단값 반복 저장은 감수한다. 다른 센서도 5초마다 쓰고 있어 비율상 부담이 늘지 않고, "변할 때만 쓰기" 로 하면 그래프가 희소해져 FE 가 계단 보간을 따로 구현해야 한다.

### 6.1 `measured_at` 을 무엇으로 쓸 것인가

**[확인]** `V1__init.sql:138-146` — `PRIMARY KEY (id, measured_at)`, `UNIQUE KEY uq_reading (tank_id, sensor_type, measured_at)`, `PARTITION BY RANGE COLUMNS(measured_at)`.

파티션 키이자 유니크 키의 일부라 파생 행도 값을 넣어야 한다. **원본 WATER_LEVEL 행의 `measured_at` 을 그대로 복사한다.**

- `sensor_type` 이 다르므로 `uq_reading` 충돌은 없다.
- 서버 `now()` 를 넣으면 **같은 그래프에서 염도만 9시간 떨어져 그려진다.** Pico 시계가 한국 시각에 UTC 라벨을 붙여 보내 `measured_at` 이 +9h 미래이기 때문이다(**[확인]** `TelemetryService.java:111-117`, `TelemetryMapper.java:97-101`, `V20260801_1__...sql` 주석 — 실측 `clockSkewSeconds 32399`). 파생값만 정직한 시각을 쓰면 오히려 화면이 깨진다.
- **판단·연산에는 `measured_at` 을 쓰지 않는다.** baseline 경과 시간, 신선도 등 시간을 계산에 쓰는 곳은 전부 `received_at` 이다. `measured_at` 은 원본과의 정렬을 맞추는 용도로만 복사한다.

### 6.2 `status` 칸

`'ESTIMATED'` 를 넣는다. `VARCHAR(20)` 에 들어가고(**[확인]** `V1__init.sql:135`), `SensorJudge` 는 연속값 판정에서 `status` 를 읽지 않으므로(**[확인]** `SensorJudge.java:66-82`, `status` 를 읽는 것은 AMMONIA 경로뿐 — :110-119) 부작용이 없다. 다른 센서의 `'RAW'` 와 구별돼 "이 행은 측정이 아니라 파생" 이라는 사실이 DB 에 남는다.

---

## 7. 구조

### 7.1 새 파일 (충돌 없음)

| 파일 | 책임 |
|---|---|
| `sensor/domain/SalinityUnits.java` | SG ↔ ppt 환산. 앵커 상수 2개만 들고 있다 |
| `sensor/domain/WaterLevelGeometry.java` | **접점 높이 상수 3개.** HW 회신이 오면 여기만 고친다 |
| `sensor/domain/TankLevelState.java` | 불리언 2개 → `OVERFILL / NORMAL / LOW / FAULT` |
| `sensor/domain/SalinityCalculator.java` | **순수 함수.** (baseline ppt, 상태) → 추정 ppt. DB·시계 없음 |
| `sensor/service/SalinityEstimator.java` | baseline 조회 + 계산기 호출 + `SensorReading` 생성 |
| `sensor/repository/TankSettingRepository.java` | `baseline_salinity`·`baseline_at` 조회 |

`WaterLevelGeometry` 는 이렇게 둔다 — **회신이 오면 숫자 세 개만 바뀐다.**

```java
/** ⚠️ HW 미회신(2026-08-02). 실측이 오면 이 세 값만 교체한다. 다른 곳에 높이가 흩어져 있지 않다. */
public static final BigDecimal LOWER_CONTACT_CM   = new BigDecimal("12.0");  // GP8
public static final BigDecimal UPPER_CONTACT_CM   = new BigDecimal("16.0");  // GP9
public static final BigDecimal BASELINE_LEVEL_CM  = new BigDecimal("14.0");  // baseline 시점 기준 수위
```

### 7.2 공용 파일 변경 — **최소 범위** (189·190·195·228·229·230 동시 진행 중)

| 파일 | 변경 | 줄 수 | 위험 |
|---|---|---|---|
| `sensor/entity/SensorType.java` | `SALINITY` 값 추가 | +1 | 🔴 **가장 큼.** 아래 참조 |
| `alert/service/SensorTypeBridge.java` | `case SALINITY ->` 1줄 | +1 | 낮음 — 컴파일이 강제한다 |
| `sensor/service/TelemetryService.java` | 파생 행을 `rows` 에 덧붙이는 호출 | +4 | 중간 |
| `alert/service/SpeciesThresholdResolver.java` | `put(..., SALINITY, ...)` 블록 | +3 | 낮음 |
| `alert/AlertProperties.java` | `Margin` 에 `salinity` 성분 | +1 | 낮음 (`@DefaultValue` 라 yml 불변) |

**`SensorType` 확장의 파급을 전수 확인했다.** `switch` 는 세 곳이고 전부 안전하다.

- **[확인]** `alert/service/SensorTypeBridge.java:44-50` — `default` 가 없어 **컴파일이 깨진다. 의도된 설계다**(:36-40 주석). 여기만 고치면 된다.
- **[확인]** `notification/entity/PushType.java:81-88` — `notification` 쪽 enum 을 받으므로 영향 없고, 이미 `case SALINITY` 가 있다.
- **[확인]** `notification/service/AlertMessageFactory.java:179-187` — 같은 이유로 영향 없고 이미 `case SALINITY` 가 있다.

**`TelemetryMapper` 는 건드리지 않는다.** 파생값은 `TelemetryService` 가 들고 있는 payload 의 원시 불리언에서 바로 만든다. 매퍼는 순수 정적 클래스라 DB(baseline)를 읽을 수 없기도 하고, 여러 티켓이 겹치는 파일이라 손대지 않는 편이 낫다.

### 7.3 흐름

```
TelemetryService.handle()
  ├ rows = TelemetryMapper.toReadings(...)            (기존, 무변경)
  ├ salinityEstimator.estimate(tankId, payload.waterLevel(), measuredAt, receivedAt)
  │     └ Optional<SensorReading> → 있으면 rows 에 추가
  ├ saveAll(rows)                                      (기존)
  └ alertPipeline.process(tankId, rows)                (기존 — 파생 행이 자동으로 판정에 포함)
```

**저장 전에 붙여야 한다.** `alertPipeline.process` 가 `rows` 를 그대로 받으므로(**[확인]** `TelemetryService.java:122`) 판정 연결에 추가 배선이 필요 없다.

### 7.4 산출을 건너뛰는 경우 (행을 만들지 않는다)

기존 규약과 같다 — 없는 값은 행을 만들지 않는다(**[확인]** `TelemetryMapper.java:22-24`).

1. `waterLevel` 객체가 `null`
2. `tankNormal`·`tankAbnormal` 중 하나라도 `null`
3. 조합이 `FAULT`(아래 노출 + 위 잠김) — 고장난 센서로 염도를 만들면 안 된다. WARN 을 남긴다
4. baseline 을 찾을 수 없다

---

## 8. 설계 검증 — 반박 시도

다른 관점에서 이 설계를 깨려고 시도한 결과다. 8건 중 **4건이 설계를 실제로 바꿨다.**

### 🔴 V-1. baseline 과 센서값이 서로 다른 어항에 있다 — **설계 변경함 · 최대 블로커**

**[확인]** `OnboardingService.java:84,104` (2026-08-02 `origin/develop` d430b46 재확인 — 190 머지로 줄 번호만 +20 밀렸고 로직은 동일하다)

```java
Long myTankId = repository.insertTank(userId, DEFAULT_TANK_NAME, request.volumeLiter(), now);
...
repository.insertTankSetting(myTankId, request.salinity(), now);   // ← 내 어항
```

**[확인]** `TelemetryService.java:37,92` — 센서값은 `DEMO_TANK_ID = 1L` 로 들어온다.

즉 **baseline 은 사용자마다 새로 생기는 어항에, 수위는 tank 1 에** 있다. `tank_setting` 에서 tank 1 을 찾으면 행이 없어 baseline 이 `null` 이고, 결국 SALINITY 행은 **또 0건**이 된다. 티켓이 고치려던 문제가 그대로 재현된다.

전례가 있다 — **[확인]** `V20260801_1__alert_measured_columns_and_tank1_clownfish_seed.sql:91` "tank 1 은 실제 물리 어항이고 흰동가리가 들어 있다. 그런데 `tank_livestock` 이 0행이라…". 어종에서 이미 같은 사고가 났고 시드로 해결했다.

**대응(3단):**
1. Flyway 시드(`V20260802_232__tank1_salinity_baseline.sql`)로 `tank_setting` 에 tank 1 행을 만든다 (`baseline_salinity=1.023`, `baseline_at=now`). 어종 시드와 같은 방식이라 전례가 있다.
2. 그래도 없으면 설정 기본값(`app.salinity.default-baseline-sg: 1.023`)으로 떨어지고 WARN 을 남긴다. 데모에서 화면이 비는 것만은 막는다.
3. 온보딩이 센서 어항에도 baseline 을 쓰게 하는 것은 **이번 범위 밖**으로 뺀다. `OnboardingService` 는 다른 흐름이고, 사용자마다 tank 1 의 baseline 을 덮어쓰면 마지막 온보딩이 이긴다 — 그건 별도 판단이 필요하다. → §9 결정필요

### 🔴 V-2. `TelemetryMapper` 의 수위 진리표가 HW 펌웨어와 어긋난다 — **설계 변경함**

**[확인]** `TelemetryMapper.java:186-208` 이 저장하는 표:

| normal | abnormal | 백엔드 | HW 근거로 본 실제 |
|---|---|---|---|
| true | true | `SENSOR_FAULT` (9) | **과수위** — `auto_control.py:352` 가 배수 펌프를 돌리는 정상 상태 |
| false | true | `HIGH` (2) | **물리적으로 불가능** — 이쪽이 고장이다 |
| true | false | `NORMAL` (1) | 정상 ✅ |
| false | false | `LOW` (0) | 저수위 ✅ |

**네 조합 중 둘이 뒤집혀 있다.** `TelemetryPayload.java:41-42` 주석("둘 다 참이면 물리적으로 불가능 = 고장")도 같은 오해 위에 서 있다.

이 표를 근거로 염도를 만들면 오류를 그대로 물려받는다. **그래서 파생 계산은 `WATER_LEVEL` 행의 상태 코드가 아니라 payload 의 원시 불리언에서 직접 한다.** 우회가 아니라 격리다 — 매퍼가 고쳐지든 말든 염도는 옳다.

매퍼 자체의 수정은 이 티켓에서 하지 않는다. 공용 파일이고, `WATER_LEVEL` 알림 문구와 HW 자동제어 해석까지 걸리는 별개 사안이다. → **별도 티켓 제안** (§9)

### 🟡 V-3. "5밴드 요구" 를 코드·Jira 어디서도 확인하지 못했다 — 근거 보강

- **[확인]** Jira `S15P11E205-232` 의 description 이 `null` 이다. 염분 관련 이슈를 전수 검색해도(232/196/187/186/185) 5단계 밴드를 명시한 이슈가 없다.
- **[확인]** FE 코드의 상태 어휘는 `normal/warning/danger` **3값**이다 — `mobile/constants/telemetry-status.ts:6-8,12-14`.
- **[확인]** 반면 백엔드 `ThresholdBand` 는 방향까지 합쳐 **5구간**을 이미 만들고 있다.

즉 "FE 가 5밴드를 요청했다" 는 구두 전달로 보이고, **코드상 5밴드는 원래 우리 것**이다. 이 사실이 §4.2 의 결론을 강화한다. 관제탑 임계값 공지(FE 가 백엔드 기준을 따른다)와도 방향이 같다.

### 🟡 V-4. SG 로 저장했으면 조용히 전부 오판했을 것 — **설계 변경함**

밴드는 ppt(26.60~33.20), 값이 SG(1.023)면 `classify()` 는 언제나 `CRITICAL` + `BELOW` 다. 예외도 로그도 없이 **"염분이 위험하게 낮습니다" 푸시가 5초마다** 나갈 뻔했다(전이 억제로 실제 발송은 1회지만 상태는 영구 위험). §5.3 이 이 반박의 결과다.

덧붙여 `notification SensorType.SALINITY` 의 `scale=1` 이 SG 를 **"1.0"** 으로 뭉갠다는 것도 같은 뿌리의 문제다.

### 🟡 V-5. 파생 행에 `now()` 를 넣으면 그래프가 9시간 갈라진다 — **설계 변경함**

처음에는 "파생값은 측정이 아니니 서버 시각을 넣자" 고 생각했다. 그러면 `measured_at` 축에서 염도만 9시간 과거로 떨어져 나온다. Pico 시계 스큐(+32399초, 실측)가 원본 행에만 걸려 있기 때문이다. §6.1 이 이 반박의 결과다.

### 🟢 V-6. 저수위 염도는 수학적으로 발산한다

`S = S0 × h0/h1` 에서 `h1 → 0` 이면 무한대다. 저수위는 아래로 열린 구간이라 상한이 없다. §3.3 에서 대표 높이를 `H_LOWER` 로 고정해 **하한만 보고**하는 것으로 처리했다. 클램프가 아니라 "이 상태에서 말할 수 있는 것은 하한뿐" 이라는 정직한 축소다.

### 🟢 V-7. 5초마다 같은 값을 판정해 알림이 폭주하지 않나

`JudgeStateStore`(Redis)가 상태 전이로 억제한다. 염도는 계단이라 상태가 안 변하면 전이도 없다. 오히려 **연속값보다 조용하다.**

### 🟢 V-8. 행이 하나 늘어 저장 실패가 늘지 않나

**[확인]** `TelemetryService.java:100-105` — `saveAll` 이 `DataIntegrityViolationException` 을 잡아 "중복 무시" WARN 만 남기고 진행한다. 5행이든 6행이든 all-or-nothing 이라 동작이 같다. 다만 **파생 행 때문에 배치 전체가 실패하면 원본 5행까지 유실**되는데, 파생 행은 `sensor_type` 이 달라 `uq_reading` 을 새로 위반할 여지가 없다. 안전하다.

---

## 9. 결정필요

| # | 항목 | 선택지 | 내 권고 |
|---|---|---|---|
| D-1 | `tank_setting.baseline_salinity` 의 단위 | (a) SG 유지 + 코드에서 ppt 변환 (b) ppt 로 마이그레이션 | **(a)** — 온보딩이 이미 SG 를 쓰고 있고, 컬럼 의미를 바꾸면 기존 행이 조용히 재해석된다. 컬럼 주석으로 못 박는다 |
| D-2 | 염도 여유폭 (`Margin.salinity`) | 값 미정 | **2.0 ppt** 로 시작. 도감 폭이 6.6 ppt 라 ±2.0 이면 주의 구간이 과하지 않다. **HW 상수로 교차검증할 수 없는 유일한 여유폭**이라 근거가 약하다는 점을 명시한다 |
| D-3 | 온보딩이 센서 어항에도 baseline 을 쓸 것인가 | (a) 안 쓴다 + 시드 (b) 쓴다 | **(a)** — (b) 는 마지막 온보딩이 tank 1 의 baseline 을 덮어쓴다 |
| D-4 | ppt→SG 응답 변환 시점 | (a) 이번 티켓 밖 (b) 포함 | **(a)** — `SensorQueryService` 는 189/190 이 잡고 있다 |
| D-5 | `baseline_water_level` 을 채울 것인가 | 현재 아무도 안 쓴다 (**[확인]** `OnboardingRepository.java:121-130` 이 `baseline_salinity`·`baseline_at`·`updated_at` 만 쓴다) | **이번엔 비워 둔다.** 27시간째 무수신이라 baseline 시점의 수위를 관측할 방법이 없다. `WaterLevelGeometry.BASELINE_LEVEL_CM` 상수가 그 역할을 대신하고, HW 회신 후 다시 본다 |
| D-6 | `TelemetryMapper` 진리표 역전 (V-2) | 별도 티켓 | **별도 티켓.** `WATER_LEVEL` 알림 문구와 HW 자동제어 해석까지 걸린다 |

---

## 10. 테스트 계획

입력이 없어도(운영 27시간 무수신 · 수위 `SENSOR_FAULT`) 픽스처로 전부 검증한다.

**`SalinityCalculatorTest`** — 순수 함수, DB·시계 없음

| DisplayName | 입력 | 기대 |
|---|---|---|
| 두 접점 모두 잠기면 과수위라 염도가 기준보다 낮다 | (true, true) | `< baseline` |
| 아래만 잠기면 정상 구간이라 염도가 기준 근처다 | (true, false) | 기준 부근 |
| 두 접점 모두 노출되면 증발이 진행돼 염도가 기준보다 높다 | (false, false) | `> baseline` |
| 위만 잠긴 조합은 물리적으로 불가능해 센서 고장이다 | (false, true) | `FAULT` → 산출 안 함 |
| 세 상태의 염도는 과수위 < 정상 < 저수위 순으로 단조다 | 3상태 | 단조 증가 |

**`SalinityUnitsTest`** — V3 주석의 두 앵커를 그대로 검증

| DisplayName | 기대 |
|---|---|
| SG 1.020 은 26.60 ppt 다 | `26.60` |
| SG 1.025 는 33.20 ppt 다 | `33.20` |
| 왕복 변환이 값을 보존한다 | `SG → ppt → SG` |

**`SalinityEstimatorTest`**

| DisplayName | 기대 |
|---|---|
| baseline 이 없으면 행을 만들지 않는다 | `Optional.empty()` |
| waterLevel 이 null 이면 행을 만들지 않는다 | `Optional.empty()` |
| 접점 한쪽이 null 이면 행을 만들지 않는다 | `Optional.empty()` |
| 파생 행의 measured_at 은 원본 수위 행과 같다 | 9시간 갈라짐 회귀 방지 (V-5) |
| 파생 행의 단위는 ppt 이고 상태는 ESTIMATED 다 | 계약 고정 |

**`SensorJudge` / `SpeciesThresholdResolver`**

| DisplayName | 기대 |
|---|---|
| 염도도 도감 범위와 여유폭으로 5구간을 만든다 | 밴드 생성 |
| 증발로 염도가 올라가면 위쪽 위험 판정과 담수 보충 안내가 나온다 | `CRITICAL`+`ABOVE` |
| 접점이 두 개뿐이라 5구간 중 최대 3구간만 도달한다 | 희소 도달 문서화 (§4.2) |

---

## 11. 구현 순서

1. `SalinityUnits` + `SalinityCalculator` + `WaterLevelGeometry` + `TankLevelState` — 순수 코드와 테스트 먼저
2. `TankSettingRepository` + `SalinityEstimator` + 기본값 폴백
3. `SensorType` 에 `SALINITY` → 컴파일 깨짐 → `SensorTypeBridge` 1줄 → `SpeciesThresholdResolver` + `AlertProperties.Margin.salinity`
4. `TelemetryService` 배선 4줄
5. Flyway `V20260802_232__tank1_salinity_baseline.sql` — `tank_setting` **INSERT 전용**. `alert` 테이블은 건드리지 않는다

커밋 규칙: `[be-feature] 요약 (S15P11E205-232)` · `Co-Authored-By: Claude` 금지 · 식별자는 영어, 한국어는 주석과 `@DisplayName` 에만 · **커밋·푸시하지 않는다.**

### 11.1 마이그레이션 파일명 (2026-08-02 관제탑 통일 · 전 세션 공통)

```
V20260802_<티켓번호>__<설명>.sql        →  V20260802_232__tank1_salinity_baseline.sql
```

날짜+순번(`V20260802_1`)을 쓰지 않는다. 여덟 세션이 동시에 도는데 서로 무엇을 집었는지 알 방법이 없어 반드시 겹친다. **티켓 번호는 세상에 하나뿐이라 충돌이 구조적으로 불가능하다.** 이 티켓은 아직 파일을 만들지 않았으므로 처음부터 새 규칙으로 만든다 — 개명도, `flyway_schema_history` 정리도 필요 없다.

`alert` 테이블은 `S15P11E205-186` 이 잠그고 있다. 이 티켓은 `tank_setting` **INSERT** 뿐이라 무관하다.

### 11.2 빌드·테스트 자원 규칙 (랩탑 메모리 5.8G · 여유 2G 안팎)

- 🔴 **`./gradlew test` 를 직접 부르지 않는다. 반드시 `/tmp/e205/runtest.sh` 를 쓴다.** 워크트리의 `backend` 에서 실행한다. `flock` 으로 한 번에 한 세션만 통과시키고(대기 상한 1시간), 락을 잡으면 Gradle 데몬을 먼저 정리해 메모리를 확보한다. **우회하지 마라** — 두 세션이 동시에 Testcontainers 를 띄우면 WSL 전체가 멎고 여덟 세션이 다 죽는다.
- 범위 지정은 인자를 그대로 넘긴다: `/tmp/e205/runtest.sh --tests "*Salinity*"`
- **커밋 직전에는 인자 없이 전체로 한 번** 돌린다.
- 컴파일만 볼 때는 `./gradlew compileJava` / `compileTestJava`. 컨테이너를 안 띄운다. **`SensorType` 확장의 파급 확인(§7.2)은 이걸로 충분하다** — `SensorTypeBridge` 컴파일 실패 여부만 보면 되기 때문이다.
- **MQTT 1883 은 전 세션 공유다. 이 티켓은 발행하지 않는다.** §10 의 테스트가 전부 픽스처 기반 단위 테스트라 브로커가 필요 없다. 195·231 과 겹칠 일이 없다.

### 11.3 리베이스

**지금 리베이스하지 않는다.** 작업 트리가 더러우면 실패한다. 구현·테스트를 끝내고 **커밋한 다음** 관제탑 지시를 받아 `origin/develop` 로 리베이스한다.

현재 기준: `origin/develop` = `d430b46` (190 머지). 내 브랜치는 2커밋 뒤처져 있다. 190 이 건드린 파일 중 **이 티켓과 겹치는 것은 없다** — `PushType`·`OnboardingService` 는 읽기만 하고 쓰지 않는다. 마이그레이션도 `CREATE TABLE user_notification_setting` 하나뿐이라 `tank_setting` 시드와 충돌하지 않는다.

---

## 12. FE 전달 경로 (2026-08-02 FE 요청 반영)

### 12.1 문제 — 염분만 앱에 갈 길이 없다

수온·pH·암모니아는 HW 가 MQTT 로 발행하고 앱이 직접 구독한다. **염분은 HW 가 만들지 못하는 유일한 값**이라 그 경로에 실릴 수 없다. 그래서 지금 홈 화면이 고정값을 띄운다(**[확인]** `mobile/app/(tabs)/home.tsx:104-112`).

FE 가 두 안을 냈고 **① 백엔드가 MQTT 로 재발행**을 선호한다(추가 연결 없음 · 수온/pH 와 같은 흐름). ② WebSocket/SSE 는 새 연결이 필요하다. **①에 동의한다.**

### 12.2 별도 토픽 vs telemetry 편승 — **별도 토픽으로 간다**

| | 별도 토픽 (채택) | `telemetry` 에 편승 |
|---|---|---|
| FE 코드 | 구독 한 줄 추가 | 무변경 |
| ACL | 2줄 (backend write + frontend read) | 1줄 (backend write) |
| **retain 충돌** | 없음 | 🔴 **치명적** — 아래 |
| **자기 수신 루프** | 없음 | 🔴 **치명적** — 아래 |
| sequence 오염 | 없음 | 유실 감지 오탐 |
| 토픽 소유권 | 백엔드 소유로 명확 | HW 소유 토픽에 끼어듦 |

편승을 버리는 결정적 이유 둘 (둘 다 **[확인]**):

1. **retain 덮어쓰기** — `telemetry` 는 `retain=true` 다(`MqttTopics.java:47-49`, EC2 실측). 같은 토픽에 두 발행자가 retain 을 쓰면 서로의 보관 메시지를 덮는다. 앱이 재접속했을 때 마지막 retained 가 우리 염분 메시지면 **수온·pH·암모니아가 통째로 빠진 payload** 를 받는다. 홈 화면이 실제로 깨진다.
2. **백엔드가 자기 발행을 자기가 구독한다** — `backend_e205` 는 `telemetry` 를 read 한다(`infra/mosquitto/acl`). 우리가 거기 쓰면 `TelemetryService.handle` 이 그것을 다시 파싱한다. `measuredAt` 이 없어 폐기되긴 하지만 5초마다 WARN 이 쌓이고, 형태가 조금만 맞으면 **파생값이 원본으로 재저장된다.**

### 12.3 토픽 이름 제안

```
smartfishtank/e205/derived/salinity
```

- `derived` 접두어가 **"측정이 아니라 산출"** 이라는 사실을 토픽 이름에 박는다. 염분은 추정값이고, 그 사실이 경로에서 지워지면 안 된다.
- ACL 은 `derived/#` **와일드카드**로 요청한다. `commands/device/#` 전례가 있고(`mqtt-topic-contract.md:51`), 앞으로 파생값이 늘어도 **HW 왕복을 다시 하지 않아도 된다.** 지금 HW 가 36시간 무응답이고 `frontend_e205_ro` 계정은 07-29 요청분이 아직 안 만들어졌다 — 왕복 횟수를 줄이는 것이 실질적인 설계 요소다.
- ⚠️ 발행은 언제나 구체 토픽으로 한다. `#` 는 ACL 전용 표현이다.

### 12.4 계약 v2.0 이 폐기한 토픽과 무엇이 다른가

`alerts/active`·`event` 는 **"경고 판단을 백엔드가 하고 `alert` 테이블에 저장한다"** 는 이유로 뺐다(`mqtt-topic-contract.md:62-66`). 이 제안은 그 결정을 되돌리는 것이 아니다.

- 폐기된 것 = **판정 결과를 MQTT 로 밀자**는 안. 그건 DB + 푸시가 이미 한다.
- 이번 것 = **센서값 자체가 백엔드에서만 생성되는 유일한 케이스**. 염분은 HW 가 만들 수 없다.

다만 `stage` 를 함께 싣는 순간 판정 결과도 흐르므로 경계가 걸친다. **정당화는 이것이다** — 접점이 세 구간뿐이라 앱이 SG 로 밴드를 나눌 수 없다(§4.2). 앱에 밴드를 맡기면 앱이 우리와 다른 임계값을 갖게 되고, 그건 오늘 관제탑이 정리한 "임계값 정본은 백엔드" 와 정면으로 어긋난다.

### 12.5 payload 계약 (안)

```json
{
  "receivedAt": "2026-08-02T02:31:07Z",
  "value": 1.02310,
  "unit": "SG",
  "stage": "CAUTION",
  "levelState": "LOW",
  "estimated": true
}
```

- **`receivedAt` 을 쓴다. `measuredAt` 이 아니다.** Pico 시계가 +9시간이라 파생값에 그것을 실으면 앱이 미래 시각을 표시한다.
- `value` 는 **SG** 다. FE 표시 단위가 SG 이고 변환은 우리가 한다. 내부 저장·판정은 ppt 그대로다(§5.3).
- `stage` 는 `Stage` enum 그대로 — `NORMAL`·`CAUTION`·`WARNING`·`DANGER` (**[확인]** `alert/domain/Stage.java:26-38`).
- `levelState` 는 세 구간 중 무엇인지. `estimated: true` 는 이 값이 측정이 아님을 앱이 UI 에 반영할 수 있게 한다(예: 물결 표시).
- `retain=true`, QoS 1. 앱이 재접속하면 마지막 염분을 즉시 받아야 카드가 비지 않는다.

### 12.6 HW 팀 ACL 요청 문구 (그대로 전달 가능)

> **[E205] mosquitto aclfile 추가 요청 — 파생값 토픽 2줄**
>
> 백엔드가 산출한 염분을 앱이 받을 경로가 없습니다. 염분은 센서가 없어 백엔드가 수위 접점으로 역산하는 값이라, Pico 가 발행하는 `telemetry` 에 실을 수 없습니다.
>
> `telemetry` 에 백엔드 쓰기 권한을 주는 방식은 검토했지만 채택하지 않았습니다. 그 토픽이 `retain=true` 라 두 발행자가 서로의 보관 메시지를 덮어써, 앱이 재접속할 때 수온·pH 가 빠진 payload 를 받게 됩니다.
>
> 아래 2줄을 `aclfile` 에 추가해 주세요.
>
> ```
> user backend_e205
> topic write smartfishtank/e205/derived/#
>
> user frontend_e205_ro
> topic read  smartfishtank/e205/derived/#
> ```
>
> 발행은 구체 토픽 `smartfishtank/e205/derived/salinity` 로만 합니다. `#` 는 앞으로 파생값이 늘어날 때 ACL 을 다시 요청하지 않기 위한 것입니다.
>
> 함께 확인 부탁드립니다 — `frontend_e205_ro` 계정 자체가 아직 EC2 에 없습니다(2026-07-29 요청분). 그 계정이 없으면 이 2줄도 효과가 없습니다.
>
> 그리고 별건으로 **수위 접점 두 개가 바닥에서 각각 몇 cm 인지** 회신 부탁드립니다. 그 값이 있어야 구간별 부피를 계산할 수 있습니다.

### 12.7 우선순위와 안전장치

FE 가 **우선순위 낮음**으로 명시했다. 알림 조회가 먼저다. 그래서 이렇게 둔다.

- 발행기는 **설정 플래그로 끈 채** 넣는다 (`app.salinity.publish.enabled: false` 기본).
- 근거 — 계약 문서의 규칙: *"코드에 미리 넣어두지 말 것. ACL 에 없는 토픽은 조용히 실패하고, 코드에 있으면 누군가 쓴다."*(`mqtt-topic-contract.md:70`). ACL 이 들어오기 전에 켜지면 **조용히 실패한다.** 플래그가 그 규칙과 "실제 값이 들어오면 바로 돈다" 를 동시에 만족시키는 유일한 형태다.
- 검증은 로컬 `mqtt-local` 왕복으로만 한다. <!-- anchor:mqtt-verify -->

---

## 13. 🔴 `/tmp/e205/runtest.sh` 가 자기 자신을 죽인다 (2026-08-02 발견 · 전 세션 영향)

**테스트를 세 번 시도했고 세 번 다 실행되지 못했다.** `build/test-results/` 가 생기지 않았다.

```
[lock] 대기 중…
[lock] 획득 — 테스트 시작 11:21:55
(끝. gradle 출력 0줄, "[lock] 해제" 없음, 종료코드 143 = SIGTERM)
```

**원인 — `pkill -f GradleDaemon` 이 자기 부모 셸을 죽인다.**

스크립트는 `exec flock … bash -c '…pkill -f GradleDaemon…'` 형태다. 그 `bash -c` 프로세스의 **커맨드라인에 스크립트 본문이 통째로 들어 있고, 거기에 `GradleDaemon` 이라는 문자열이 있다.** `pkill -f` 는 커맨드라인 전체를 훑으므로 자기 자신이 매치된다.

**[확인]** 실증:

```
$ bash -c 'pgrep -af "GradleDaemon"'
3411133 bash -c pgrep -af "GradleDaemon"      ← 자기 자신이 목록에 있다
```

**고칠 방법 (한 줄, 관제탑 승인 필요 — 공용 파일이라 임의로 안 고쳤다):**

```bash
pkill -f "[G]radleDaemon" 2>/dev/null      # 대괄호가 자기 매치를 끊는다
```

정규식 `[G]radleDaemon` 은 문자열 `GradleDaemon` 을 매치하지만, 스크립트 자신의 커맨드라인에 있는 리터럴 `[G]radleDaemon` 은 매치하지 않는다.

**⚠️ 파급** — 종료코드 143 은 파이프에 물리면(`| tail`) 가려진다. 이 스크립트를 쓴 다른 세션이 **테스트가 통과했다고 오인했을 수 있다.** 관제탑에 보고했다.

**부수 발견** — 백그라운드로 실행되는 명령은 저장된 작업 디렉터리가 아니라 **레포 루트에서 시작한다.** `backend` 로 명시적으로 `cd` 해야 `./gradlew` 를 찾는다. 이건 스크립트 문제가 아니라 실행 환경 특성이다. **`SUBACK 0x80` 으로 ACL 거부를 감지할 수 없다**는 실측이 있다(`mqtt-topic-contract.md:96-116`). 다만 1883 은 전 세션 공유라 발행 테스트는 195·231 과 시각을 겹치지 않게 잡는다.

### 12.8 이 절에서 늘어난 결정필요

| # | 항목 | 권고 |
|---|---|---|
| D-7 | 같은 값이 채널마다 단위가 다르다 — 푸시는 `psu`(`notification SensorType:35`), MQTT 는 `SG` | **그대로 둔다.** 푸시는 문장이라 psu 가 자연스럽고, 카드는 SG 가 관례다. 다만 **의도된 차이임을 양쪽 주석에 남긴다** — 아니면 누가 "버그" 로 통일하려 든다 |
| D-8 | 발행 주기 | **상태가 바뀔 때만.** 염도는 3단 계단이라 5초마다 같은 값을 밀 이유가 없다. `retain=true` 라 앱은 재접속 시 마지막 값을 받는다 |
