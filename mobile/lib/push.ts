import * as Notifications from "expo-notifications";

/**
 * 알림 권한 상태.
 *
 * 안드로이드 13부터 알림은 사용자에게 물어봐야 하는 권한이다.
 * OS가 앱마다 답을 기억하고 있어, 두 번째부터는 팝업 없이 그 답이 즉시 돌아온다.
 *
 * denied는 사용자가 거부한 상태다. 이때는 코드로 다시 물어볼 수 없고
 * 사용자가 기기 설정에서 직접 켜야 한다.
 */
export type PushPermission = "granted" | "denied";

/**
 * 현재 권한 상태만 확인한다. 팝업이 뜨지 않는다.
 *
 * 알림 설정 화면에서 안내 배너를 띄울지 판단할 때 쓴다.
 * 여기서 requestPermission을 부르면 화면을 열 때마다 팝업이 뜰 수 있다.
 */
export async function getPermission(): Promise<PushPermission> {
  try {
    const { granted } = await Notifications.getPermissionsAsync();
    return granted ? "granted" : "denied";
  } catch (error) {
    console.warn("알림 권한 상태를 확인하지 못했습니다.", error);
    return "denied";
  }
}

/**
 * 권한을 요청한다. 아직 안 물어본 상태라면 팝업이 뜬다.
 *
 * 홈 화면 진입 시 부른다. 이미 답한 사용자에게는 팝업 없이 저장된 답이 돌아온다.
 */
export async function requestPermission(): Promise<PushPermission> {
  try {
    const { granted } = await Notifications.requestPermissionsAsync();
    return granted ? "granted" : "denied";
  } catch (error) {
    console.warn("알림 권한을 요청하지 못했습니다.", error);
    return "denied";
  }
}

/**
 * FCM 토큰을 발급받는다. 실패하면 null.
 *
 * ⚠️ getExpoPushTokenAsync가 아니다.
 *    그건 ExponentPushToken[...] 형태로 Expo 서버를 경유하는 값이라,
 *    Firebase Admin SDK로 직접 발송하는 우리 백엔드가 쓸 수 없다.
 *
 * 토큰은 파이어베이스가 발급해 폰 안에 보관한다. 앱은 저장하지 않고
 * 필요할 때마다 물어봐서 서버에 전달만 한다.
 */
export async function getToken(): Promise<string | null> {
  try {
    const { data } = await Notifications.getDevicePushTokenAsync();
    return data;
  } catch (error) {
    console.warn("FCM 토큰을 발급받지 못했습니다.", error);
    return null;
  }
}
