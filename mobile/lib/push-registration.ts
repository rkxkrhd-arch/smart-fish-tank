import { registerPushToken } from "@/lib/api/push";
import { syncNotificationSettingsWithPermission } from "@/lib/notification-sync";
import { getToken, requestPermission } from "@/lib/push";
import { getUserId } from "@/lib/storage";

/**
 * 알림 권한을 요청하고, 허용됐으면 FCM 토큰을 서버에 등록한다.
 *
 * 홈 화면에 들어올 때마다 부른다. 스플래시에서 하지 않는 이유는 두 가지다.
 *   - 권한 팝업이 뜨는 동안 앱이 다음 화면으로 못 넘어간다.
 *   - 알림을 거부하면 앱 자체를 못 쓰게 된다. 알림은 부가 기능이다.
 *
 * 팝업은 최초 1회만 뜬다. 이미 답한 사용자에게는 OS가 저장된 답을 즉시 돌려준다.
 * 거부한 사용자는 코드로 다시 물어볼 수 없고, 기기 설정에서 직접 켜야 한다.
 *
 * 어느 단계에서 실패하든 조용히 끝난다. 알림만 안 오고 앱은 그대로 동작한다.
 * 다음에 홈에 들어올 때 다시 시도한다.
 */
export async function registerPushIfAllowed(): Promise<void> {
  const permission = await requestPermission();

  // 🔴 권한 답을 받은 **직후**가 서버 설정을 맞출 자리다. 아래 early return 보다 앞이어야 한다 —
  //    정리가 필요한 경우가 바로 "권한이 꺼져 있는" 경우이기 때문이다.
  //    거부한 사용자는 여기서 리턴하므로, 뒤에 두면 서버는 영영 켜진 줄 안다.
  await syncNotificationSettingsWithPermission(permission);

  if (permission !== "granted") return;

  const token = await getToken();
  if (token === null) return;

  // 홈에 도달했다는 건 온보딩을 마쳤다는 뜻이라 user_id 는 항상 있다.
  // 그래도 저장소 읽기가 실패할 수 있으니 확인한다.
  const userId = await getUserId();
  if (userId === null) {
    console.warn("user_id가 없어 FCM 토큰을 등록하지 못했습니다.");
    return;
  }

  await registerPushToken(userId, token);
}
