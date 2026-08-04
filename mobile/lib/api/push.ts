import { apiPost } from "@/lib/api-client";

/**
 * FCM 토큰을 서버에 등록한다.
 *
 * 홈 화면에 들어올 때마다 부른다. "지난번과 같으면 생략" 하지 않는다.
 * DB가 초기화되면 서버엔 토큰이 없는데 앱은 등록됐다고 착각해서
 * 푸시가 조용히 안 나가는 상태가 되기 때문이다. 매번 보내면 저절로 복구된다.
 *
 * 서버는 fcm_token UNIQUE 로 upsert 하므로 중복 행이 쌓이지 않는다.
 *
 * ⚠️ user_id 는 본문이 아니라 X-User-Id 헤더로 보낸다.
 *    본문에 넣으면 무시되고, 빠뜨리면 400 이 난다.
 */
export async function registerPushToken(
  userId: number,
  token: string,
): Promise<boolean> {
  const result = await apiPost(
    "/api/v1/push-tokens",
    { token, platform: "ANDROID" },
    { headers: { "X-User-Id": String(userId) } },
  );

  if (!result.ok) {
    // 등록에 실패해도 앱은 그대로 동작한다. 알림만 안 온다.
    // 다음에 홈에 들어올 때 다시 시도한다.
    console.warn("FCM 토큰 등록에 실패했습니다:", result.reason);
    return false;
  }

  return true;
}
