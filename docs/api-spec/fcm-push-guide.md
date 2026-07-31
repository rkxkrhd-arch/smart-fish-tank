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
  "notification": { "title": "...", "body": "..." },
  "data": {
    "type": "WATER_QUALITY_CRITICAL",
    "tankId": "7",
    "alertId": "42"
  }
}
```

- `data` 의 값은 **전부 문자열**이다. FCM 규격상 숫자를 그대로 못 넣는다. `Number(tankId)` 로 변환해 쓸 것.
- `alertId` 는 **없을 수 있다.** 경보에 연결되지 않은 알림(예: 급여 완료)에는 안 들어간다.

### `data.type` — 화면 분기 계약

| 값 | 의미 |
|---|---|
| `FEEDING_DONE` | 급여 완료 |
| `FEEDING_FAILED` | 급여 실패(사료 걸림, 기기 오류) |
| `DEVICE_OFFLINE` | 기기 연결 끊김 |
| `WATER_QUALITY_WARNING` | 수질 주의 |
| `WATER_QUALITY_CRITICAL` | 수질 위험 |

**이 문자열은 계약이다.** 값을 바꾸거나 지우려면 양쪽 합의가 필요하다. FE 는 알 수 없는 `type` 이 와도 앱이 죽지 않게 기본 분기를 둘 것.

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
  const { type, tankId, alertId } = res.notification.request.content.data;
  // type 으로 분기 → Number(tankId) 로 상세 이동
});
```

---

## 7. 알아둘 동작

**같은 어항의 같은 `type` 은 10분에 한 번만 나간다.** 기기 연결이 불안정하면 `OFFLINE↔ONLINE` 이 반복되는데(플래핑), 그대로 내보내면 알림 폭탄이 된다. 테스트 중 "왜 두 번째가 안 오지?" 싶으면 이것 때문이다. 설정값은 `FCM_DEDUP_WINDOW_MINUTES`.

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
