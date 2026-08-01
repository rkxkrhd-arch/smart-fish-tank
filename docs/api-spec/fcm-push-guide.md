# FCM 푸시 알림 — FE 연동 가이드

> 대상: FE(React Native / Expo) · 작성: BE
> 관련: Epic `S15P11E205-115` / Story `S15P11E205-116`
> Firebase 프로젝트: `smartfishtank-e205`

백엔드는 발송 준비가 끝났다(`-117` `-118` `-119`). 이 문서대로 하면 붙는다.

---

## 0. 시작 전 — 팀에서 먼저 정할 것

**`android.package` 를 정해야 한다.** `mobile/app.json` 에 아직 없다.

```json
"android": {
  "package": "com.smartfishtank.e205",
  "adaptiveIcon": { ... }
}
```

Firebase 앱 등록에 필수이고, **한 번 등록하면 바꿀 때 앱을 다시 등록해야 한다.** 지금 확정하고 가는 게 싸다.

---

## 1. Android 앱 등록 (FE만 가능)

```
Firebase 콘솔 → 프로젝트 설정 → 내 앱 → Android
  패키지 이름: app.json 의 android.package 와 정확히 일치
  → google-services.json 다운로드 → mobile/ 에 배치
```

`google-services.json` 은 **비밀이 아니다. 커밋해도 된다.** 앱 바이너리에 어차피 들어간다.
(루트 `.gitignore` 가 막는 건 백엔드 서비스 계정 키뿐이며, `google-services.json` 은 걸리지 않는 것을 확인했다.)

---

## 2. ⚠️ Development Build 가 필요하다

**Expo SDK 53부터 Expo Go 에서 Android 원격 푸시가 지원 중단됐다.** Expo Go 로는 토큰 발급도 수신도 안 된다. EAS Build 또는 로컬 prebuild 로 development build 를 한 번 만들어야 한다.

이게 이 작업에서 가장 시간이 오래 걸리는 단계다. 먼저 시작하는 게 좋다.

---

## 3. 토큰 획득

```bash
npx expo install expo-notifications expo-device
```

```ts
import * as Notifications from 'expo-notifications';

const { status } = await Notifications.requestPermissionsAsync();
if (status !== 'granted') return;

// ⚠️ getExpoPushTokenAsync() 가 아니다.
//    그건 ExponentPushToken[...] 을 주는데, Expo 서버 경유용이라
//    우리 백엔드(Firebase Admin SDK)가 쓸 수 없다.
const { data: fcmToken } = await Notifications.getDevicePushTokenAsync();
```

**토큰은 갱신될 수 있다.** `addPushTokenListener` 로 변경을 감지해 재등록할 것. 재등록은 안전하다(아래 upsert).

---

## 4. 백엔드 API

**인증 헤더는 없다.** 로그인이 최후순위로 밀려 시연 범위에서 빠졌고, 팀 표준대로
`X-User-Id` 헤더로 사용자를 식별한다. `tanks`·`species` 와 같은 방식이다.

```
X-User-Id: 1        ← 필수. 빠뜨리면 400
```

아래 응답은 로컬에서 실제로 호출해 확인한 값이다.

### 등록

```http
POST /api/v1/push-tokens
X-User-Id: 1
Content-Type: application/json

{ "token": "<fcmToken>", "platform": "ANDROID" }
```

| 상황 | 응답 |
|---|---|
| 성공 | `201` `{"success":true}` |
| 같은 토큰 재등록 | `201` — 행이 늘지 않고 갱신된다(upsert). 앱 시작마다 호출해도 된다 |
| `platform` 이 `ANDROID` 가 아님 | `400` `C001` |
| `token` 이 빈 문자열 | `400` `C001` — `"token: token 은 필수입니다"` |
| `X-User-Id` 누락 / 숫자 아님 | `400` `C001` |

> 오류 응답 본문은 `{"success":false,"error":{"code":"C001","message":"입력값이 올바르지 않습니다."}}`
> 형태로 통일돼 있다. 상세 원인은 서버 로그에만 남긴다(내부 구조 노출 방지).
> **`platform` 오류와 본문 파싱 오류가 같은 메시지로 나오니**, 400 이 나면 이 문서의
> 조건을 위에서부터 대조해보는 게 빠르다.

> **iOS 는 이번 범위에서 제외했다**(APNs 인증키에 Apple Developer Program 이 필요).
> RN 특성상 `Platform.OS.toUpperCase()` 로 `"IOS"` 를 보내기 쉬운데, 그러면 400 이다.
> iOS 기기에서는 등록 호출 자체를 건너뛰도록 분기할 것.

### 해제 (로그아웃)

```http
DELETE /api/v1/push-tokens/{token}
X-User-Id: 1
```

| 상황 | 응답 |
|---|---|
| 성공 | `204` |
| 없는 토큰 | `204` — 멱등이다. 두 번 호출해도 에러가 아니다 |
| **남의 토큰** | `204` 지만 **삭제되지 않는다** — `X-User-Id` 와 소유자가 다르면 무시 |

---

## 5. 우리가 보내는 payload

```json
{
  "notification": { "title": "수온이 높습니다", "body": "29.3℃ · 권장 24.0~27.0℃ · 쿨러와 환기를 확인해 주세요" },
  "data": {
    "type": "SENSOR_ABNORMAL", "tankId": "7", "alertId": "123",
    "severity": "WARNING", "measuredAt": "2026-07-30T01:47:50Z",
    "sensorType": "TEMPERATURE", "value": "29.3", "unit": "C",
    "direction": "ABOVE", "thresholdMin": "24.0", "thresholdMax": "27.0"
  }
}
```

`notification` 은 **사람이 읽는 문장**, `data` 는 **앱이 쓰는 기계값**이다. 문장을 그대로 띄워도 되고, `data` 로 직접 조립해도 된다. 앱이 완전히 종료된 상태에서 OS 가 띄우는 알림에는 `notification` 쪽이 쓰인다.

- `data` 의 값은 **전부 문자열**이다. FCM 규격상 숫자를 그대로 못 넣는다. `Number(value)` 로 변환해 쓸 것.
- **없는 필드는 키 자체가 없다.** FCM 은 `null` 을 직렬화하지 못한다. `data.value` 를 무조건 읽지 말고 `undefined` 를 전제로 쓸 것.

### 5-1. 정보는 네 개의 독립 축으로 온다 ⭐

`TEMP_HIGH` · `PH_LOW` 식으로 타입을 쪼개지 않았다. 센서 6종 × 방향 2 × 심각도 3 이면 조합이 폭발하고, **센서가 하나 늘 때마다 FE 의 `switch` 를 고쳐야 한다.** 그래서 축을 나눴다.

| 축 | 값 | FE 가 이걸로 고르는 것 |
|---|---|---|
| `type` | `SENSOR_ABNORMAL` · `SENSOR_RECOVERED` · `SENSOR_FAULT` · `DEVICE_OFFLINE` · `FEEDING_DONE` · `FEEDING_FAILED` | **화면** |
| `sensorType` | `TEMPERATURE` · `PH` · `AMMONIA` · `WATER_LEVEL` · `SALINITY` · `FRESHWATER_LEVEL` | **아이콘·라벨** |
| `direction` | `ABOVE` · `BELOW` | **문구 방향(↑↓)** |
| `severity` | `INFO` · `WARNING` · `CRITICAL` | **표시 강조(색·소리)** |

**이렇게 하면 센서가 늘어도 FE 코드가 바뀌지 않는다.** 그게 이 구조의 목적이다.

> ⚠️ **`WATER_QUALITY_WARNING` / `WATER_QUALITY_CRITICAL` 은 제거됐다.**
> 심각도를 타입에 섞은 형태였다. `type=SENSOR_ABNORMAL` + `severity=WARNING|CRITICAL` 로 같은 정보를 표현한다.
> 이 문서의 이전 판을 보고 구현했다면 그 분기를 바꿔야 한다.

### 5-2. `data` 필드 표

**공통 — 항상 들어온다**

| 키 | 예 | 비고 |
|---|---|---|
| `type` | `SENSOR_ABNORMAL` | 화면 분기 |
| `tankId` | `7` | 대상 어항 |
| `severity` | `WARNING` | 표시 강조 |

**선택 — 상황에 따라 없을 수 있다**

| 키 | 예 | 없는 경우 |
|---|---|---|
| `alertId` | `123` | 경보에 연결되지 않은 알림(급여 완료 등) |
| `sensorType` | `TEMPERATURE` | 센서와 무관한 알림(급여·기기 오프라인) |
| `measuredAt` | `2026-07-30T01:47:50Z` | 측정 시각이 없는 알림 |

`measuredAt` 은 **UTC ISO-8601** 이고 센서가 값을 **측정한** 시각이다. 발송 시각이 아니다 — 알림이 밀리면 둘이 크게 벌어지는데, 사용자에게 의미 있는 건 측정 시각이다. 표시용 로컬 변환은 FE 가 한다.

**센서 경보일 때 추가 — 범위형 센서**

| 키 | 예 | 비고 |
|---|---|---|
| `value` | `29.3` | 실측값 |
| `unit` | `C` | HW 가 보낸 원본 단위 문자열. **표시에는 쓰지 말 것**(`C`/`c` 중 무엇이 올지 보장 없음) |
| `direction` | `ABOVE` | 상한 초과 / 하한 미달 |
| `thresholdMin` | `24.0` | **판단 근거** |
| `thresholdMax` | `27.0` | **판단 근거** |

> 🔑 **`thresholdMin/Max` 를 꼭 화면에 보여줄 것.** 값만 보여주면 사용자는 *"29.3℃가 왜 문제야?"* 를 알 수 없다. **기준이 함께 있어야 근거가 된다.** 한쪽만 오는 센서도 있다(보충수 잔량은 하한만).

**센서 경보일 때 추가 — 암모니아**

암모니아는 **범위가 아니라 등급**이다. 시약(Ammonia Alert)의 반응 색상을 읽어 단계를 판정하므로 연속 수치가 아니다. `thresholdMin/Max` 대신 이렇게 온다.

| 키 | 예 | 비고 |
|---|---|---|
| `grade` | `ALARM` | `SAFE` · `ALERT` · `ALARM` · `TOXIC` |
| `value` | `2` | 등급의 크기 (`SAFE`=0 … `TOXIC`=3) |
| `unit` | `LEVEL` | 수치가 아님을 뜻한다 |
| `ppmRef` | `0.2` | 해당 등급의 기준 농도. 시약 로트마다 달라 **없을 수 있다** |

**→ 센서 종류에 따라 필드 구성이 다르다.** `data` 를 고정 스키마로 파싱하지 말고 **공통 필드 + 있으면 읽기**로 다룰 것.

### 5-3. 앞으로 늘어날 필드

HW 자동 조치 정보(`actuator` · `actionBy`)를 **지금은 보낼 수 없다.** 자동제어 주체가 HW 인데 액추에이터 상태를 실어올 `state` 토픽이 브로커 ACL 에 없다(2026-07-30 실측). 확인할 수 없는 것을 *"쿨링팬을 가동해 수온을 낮췄습니다"* 라고 단정하면 안 되므로 뺐다.

`state` 가 생기면 **위 네 축을 건드리지 않고 `data` 에 필드만 추가**된다. 그래서 FE 는 **모르는 키가 와도 무시**하고, **모르는 `type` 이 와도 앱이 죽지 않게** 기본 분기를 둘 것.

---

## 6. 수신 핸들러

```ts
// 포그라운드에서도 배너를 띄우려면
Notifications.setNotificationHandler({
  handleNotification: async () => ({
    shouldShowBanner: true,
    shouldPlaySound: true,
    shouldSetBadge: false,
  }),
});

// 탭했을 때 이동
Notifications.addNotificationResponseReceivedListener(res => {
  const d = res.notification.request.content.data;

  // 축을 따로 읽는다 — type 하나로 전부 분기하려 하면 센서가 늘 때마다 여기를 고쳐야 한다.
  switch (d.type) {
    case 'SENSOR_ABNORMAL':
    case 'SENSOR_RECOVERED':
    case 'SENSOR_FAULT':
      // 아이콘은 d.sensorType, 강조는 d.severity, 화살표는 d.direction 으로 고른다
      router.push(`/tanks/${Number(d.tankId)}/alerts/${d.alertId ?? ''}`);
      break;
    case 'FEEDING_DONE':
    case 'FEEDING_FAILED':
      router.push(`/tanks/${Number(d.tankId)}/feeding`);
      break;
    default:
      // 모르는 type — 서버가 축을 늘렸을 수 있다. 죽지 않고 어항 상세로 보낸다.
      router.push(`/tanks/${Number(d.tankId)}`);
  }
});
```

---

## 7. 알아둘 동작

**센서 경보는 상태가 바뀔 때만 온다.** 센서는 5초 주기다. 이상치가 지속되는 동안 매번 보내면 시간당 720건이라, 이렇게 보낸다.

| 전이 | 알림 |
|---|---|
| 정상 → 이상 | `SENSOR_ABNORMAL` **1회** |
| 이상 유지 | **없음** (서버가 `last_alert_at` 만 갱신) |
| 이상 → 정상 | `SENSOR_RECOVERED` **1회** |

테스트 중 "이상치를 계속 넣는데 왜 한 번만 오지?" 싶으면 정상 동작이다.

**같은 어항·같은 종류·같은 센서는 창(window) 안에 한 번만 나간다.** 임계값 경계에서 값이 오르내리면(플래핑) `ABNORMAL ↔ RECOVERED` 가 반복되는데, 그대로 내보내면 알림 폭탄이 된다.

**창의 길이가 알림 종류마다 다르다.** 하나로 통일할 수 없었다 — 기기 끊김은 실측상 11~12분 주기로 반복돼서 10분 창이면 하루 130건이 나오고, 그렇다고 60분으로 통일하면 암모니아 위험 경보가 한 시간에 한 번밖에 못 나간다.

| 종류 | 기본 창 | 환경변수 |
|---|---|---|
| `SENSOR_ABNORMAL` · `SENSOR_RECOVERED` | **10분** | `FCM_DEDUP_SENSOR_MINUTES` |
| `DEVICE_OFFLINE` · `SENSOR_FAULT` | **60분** | `FCM_DEDUP_CONNECTIVITY_MINUTES` |
| `FEEDING_DONE` · `FEEDING_FAILED` | **10분** | `FCM_DEDUP_EVENT_MINUTES` |

`SENSOR_FAULT` 가 센서 쪽이 아니라 연결 쪽인 이유 — 값이 범위를 벗어난 게 아니라 **값이 오지 않는** 상황이고, 원인이 네트워크·전원이라 기기 끊김과 똑같이 몇 분 단위로 반복된다.

> ⚠️ **테스트할 때 주의.** `DEVICE_OFFLINE` 을 확인하려면 기본값에서 **한 시간을 기다려야** 한다. 개발 중에는 `FCM_DEDUP_CONNECTIVITY_MINUTES=1` 로 낮춰 두는 게 빠르다.

억제 키에 **센서가 포함**되므로 수온과 pH 가 동시에 이상이면 **둘 다 온다.** 하나가 다른 하나를 막지 않는다.

**죽은 토큰은 서버가 자동 정리한다.** 앱 삭제·재설치로 무효가 된 토큰은 발송 결과(`UNREGISTERED`)를 보고 서버가 지운다. FE 가 따로 할 일은 없다.

---

## 8. 연동 순서 제안

등록 API 를 못 불러도 **푸시 수신 검증은 먼저 할 수 있다.** 인증이 개방돼 있어 등록 API 도
바로 부를 수 있지만, 아래 순서가 여전히 가장 빠르다.

1. FE: 앱 등록 → dev build → `getDevicePushTokenAsync()` 로 토큰을 **console.log**
2. FE → BE: 그 토큰 문자열 전달
3. BE: 토큰을 직접 넣고 발송 → **폰에 알림이 뜨는지 확인** ← 첫 end-to-end
4. 등록/해제 API 를 앱에 연결 (`X-User-Id` 헤더만 붙이면 된다)

3번까지는 경보 도메인 없이도 가능하다.

---

## 부록 A — `X-User-Id` 는 임시다

로그인(`-58`)이 붙기 전까지만 쓰는 방식이다. **인증만 끄고 인가는 살아 있다** —
서버는 이 헤더의 값을 그대로 사용자로 믿되, 남의 자원은 여전히 건드리지 못한다.
`-58` 이후에는 헤더가 사라지고 JWT 로 바뀌므로, FE 는 헤더를 넣는 지점을 한 곳에
모아두면 교체가 쉽다.

## 부록 B — 로컬 데모 시드 (BE용)

이 워크트리는 **`smartfishtank_fcm`** 스키마를 쓴다(MQTT 브랜치와 Flyway 충돌 방지).
그쪽 `V2` 의 데모 시드가 이 스키마에는 적용되지 않으므로, 로컬 테스트용 행은 수동으로 넣는다.
**마이그레이션으로 만들지 말 것** — `develop` 에서 `V2` 와 중복 키로 충돌한다.

앱을 한 번 띄워 Flyway 가 테이블을 만든 뒤 실행한다.

```sql
USE smartfishtank_fcm;

INSERT INTO `user` (email, password_hash, nickname, status, created_at, updated_at)
VALUES ('demo@e205.com', 'x', '데모', 'ACTIVE', NOW(3), NOW(3));
SET @uid = LAST_INSERT_ID();

INSERT INTO tank (owner_id, name, created_at, updated_at)
VALUES (@uid, '데모 어항', NOW(3), NOW(3));
SET @tid = LAST_INSERT_ID();

INSERT INTO tank_member (tank_id, user_id, created_at)
VALUES (@tid, @uid, NOW(3));

SELECT @uid AS user_id, @tid AS tank_id;
```

`user_id` 는 `X-User-Id` 헤더에, `tank_id` 는 발송 대상 조회에 쓴다.
`tank`·`tank_member` 까지 넣는 이유는 `findFcmTokensByTankId` 가 그 조인을 타기 때문이다.
