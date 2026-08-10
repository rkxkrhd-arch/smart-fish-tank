import AsyncStorage from "@react-native-async-storage/async-storage";

import {
  getNotificationSettings,
  NotificationSettings,
  updateNotificationSettings,
} from "@/lib/api/notification-settings";
import { getPermission } from "@/lib/push";
import { getUserId } from "@/lib/storage";

/**
 * OS 알림 권한과 서버의 알림 설정을 맞춘다.
 *
 * <h2>왜 필요한가</h2>
 *
 * 시스템 알림을 꺼도 **서버는 그 사실을 모른다.** 온보딩이 기본행을 전부 켜짐으로 만들고
 * (`NotificationSettingService.createDefaults`) 사용자가 앱 안의 토글을 건드린 적이 없으면
 * 계속 `true` 다. 그래서 서버는 알림을 계속 만들고 **알림 목록에 쌓인다** —
 * 사용자는 "껐는데 왜 뜨냐" 가 된다.
 *
 * <h2>🔴 서버 설정은 두 가지를 겸한다</h2>
 *
 * <pre>
 * 푸시 발송 여부      PushTokenRepository 가 이 값을 본다
 * 알림 배달 여부      alert_delivery fan-out 이 이 값을 본다 (V20260806_253)
 * </pre>
 *
 * 즉 끄면 푸시만 안 오는 게 아니라 **알림 목록에도 안 남는다.**
 * 그게 이 동기화의 목적이지만, 뒤집으면 **끈 동안 발생한 알림은 나중에 켜도 못 본다.**
 * 쓰기 시점 배달이라 소급이 없다. 의도된 손실이다.
 */

/**
 * 권한 때문에 강제로 끄기 **직전**의 설정.
 *
 * 🔴 이 값이 없으면 권한을 다시 켰을 때 무엇으로 되돌릴지 알 수 없다. 서버는 전부 `false` 고,
 *    그건 "사용자가 다 껐다" 와 구분되지 않는다. 서버에 컬럼을 두면 기기를 바꿔도 살아남지만
 *    백엔드 변경이 필요해서, 지금은 로컬에 둔다(2026-08-04 결정).
 *
 * ⚠️ 그래서 **앱을 재설치하면 이 기억이 사라진다.** 그때는 전부 꺼진 채로 남고
 *    사용자가 직접 켜야 한다. 감수하기로 한 손실이다.
 */
const SUPPRESSED_SNAPSHOT_KEY = "notification_settings_before_suppress";

const ALL_OFF: NotificationSettings = {
  lowWaterRefill: false,
  temperature: false,
  salinity: false,
  ph: false,
  ammonia: false,
  feeding: false,
  behavior: false,
};

const ALL_ON: NotificationSettings = {
  lowWaterRefill: true,
  temperature: true,
  salinity: true,
  ph: true,
  ammonia: true,
  feeding: true,
  behavior: true,
};

function hasAnyOn(settings: NotificationSettings): boolean {
  return Object.values(settings).some(Boolean);
}

async function readSnapshot(): Promise<NotificationSettings | null> {
  try {
    const raw = await AsyncStorage.getItem(SUPPRESSED_SNAPSHOT_KEY);
    if (raw === null) return null;

    const parsed = JSON.parse(raw) as Partial<NotificationSettings>;

    // 저장 당시와 키가 다를 수 있다(항목이 늘어난 뒤 업데이트한 경우).
    // 모르는 키는 켜짐으로 채운다 — 덜 받는 쪽보다 낫다.
    return { ...ALL_ON, ...parsed };
  } catch (error) {
    console.warn("알림 설정 스냅샷을 읽지 못했습니다:", error);
    return null;
  }
}

async function writeSnapshot(settings: NotificationSettings): Promise<void> {
  try {
    await AsyncStorage.setItem(SUPPRESSED_SNAPSHOT_KEY, JSON.stringify(settings));
  } catch (error) {
    console.warn("알림 설정 스냅샷을 저장하지 못했습니다:", error);
  }
}

async function clearSnapshot(): Promise<void> {
  try {
    await AsyncStorage.removeItem(SUPPRESSED_SNAPSHOT_KEY);
  } catch (error) {
    console.warn("알림 설정 스냅샷을 지우지 못했습니다:", error);
  }
}

/**
 * 권한 상태에 맞춰 서버 설정을 정리한다. **바뀐 게 없으면 아무 요청도 보내지 않는다.**
 *
 * <pre>
 * 권한 꺼짐 + 서버에 켜진 항목 있음   스냅샷 저장 → 전부 false 로 PUT
 * 권한 켜짐 + 스냅샷 있음             스냅샷으로 복원 → 스냅샷 삭제
 * 그 외                               아무것도 안 함
 * </pre>
 *
 * 🔴 **권한이 켜져 있는데 스냅샷이 없으면 건드리지 않는다.** 그 경우의 서버 값은
 *    사용자가 직접 정한 것이다. 여기서 전부 켜면 **사용자가 끈 항목이 되살아난다.**
 *
 * 실패해도 조용히 끝난다 — 다음 진입에서 다시 시도한다. 알림 설정은 부가 기능이라
 * 여기서 사용자를 막을 이유가 없다.
 *
 * @returns 서버 설정을 실제로 바꿨으면 새 값, 아무것도 안 했으면 `null`
 */
export async function syncNotificationSettingsWithPermission(
  /**
   * 이미 권한을 물어본 호출자가 그 답을 넘긴다. 생략하면 여기서 조회한다.
   *
   * 넘기는 쪽이 정확하다 — `registerPushIfAllowed` 는 `requestPermission()` 으로 팝업을
   * 띄우고 답을 받는데, 그 직후 `getPermission()` 을 또 부르면 **답이 반영되기 전 값**을
   * 읽을 수 있다.
   */
  knownPermission?: string,
): Promise<NotificationSettings | null> {
  const userId = await getUserId();
  if (userId === null) return null;

  const permission = knownPermission ?? (await getPermission());
  const granted = permission === "granted";

  const snapshot = await readSnapshot();

  // ── 권한이 켜졌다. 껐을 때 기억해 둔 값으로 되돌린다. ──────────────────
  if (granted) {
    if (snapshot === null) return null;

    const ok = await updateNotificationSettings(userId, snapshot);
    if (!ok) return null;   // 다음 진입에서 다시 시도한다. 스냅샷을 남겨 둔다.

    await clearSnapshot();
    return snapshot;
  }

  // ── 권한이 꺼져 있다. 서버에 켜진 항목이 남아 있으면 내린다. ──────────
  const current = await getNotificationSettings(userId);
  if (!current.ok) return null;
  if (!hasAnyOn(current.settings)) return null;   // 이미 전부 꺼짐. 요청 불필요.

  // 🔴 PUT 보다 먼저 저장한다. 순서를 바꾸면 PUT 성공 뒤 앱이 죽었을 때
  //    복원할 값이 사라진다 — 서버는 전부 false 인데 되돌릴 근거가 없다.
  //    스냅샷만 남고 PUT 이 실패하는 쪽은 다음 진입에서 자연히 복구된다.
  await writeSnapshot(current.settings);

  const ok = await updateNotificationSettings(userId, ALL_OFF);
  if (!ok) return null;

  return ALL_OFF;
}
