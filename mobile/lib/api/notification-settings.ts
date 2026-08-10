import { apiGet, apiPut } from "@/lib/api-client";

/**
 * 알림 종류별 on/off.
 *
 * ⚠️ 이건 표시 필터가 아니라 **발송 필터**다.
 *    서버가 경보를 보내기 전에 이 설정을 보고 거른다.
 *    앱이 받아서 숨기는 게 아니라, 꺼두면 애초에 푸시가 안 온다.
 *
 * 키 이름은 서버 계약이다. 화면 목록(notification-settings-mock.ts)의 id 와 같아야 한다.
 */
export type NotificationSettings = {
  lowWaterRefill: boolean;
  temperature: boolean;
  salinity: boolean;
  ph: boolean;
  ammonia: boolean;
  feeding: boolean;
  behavior: boolean;
};

export type SettingsResult =
  | { ok: true; settings: NotificationSettings }
  | { ok: false };

export async function getNotificationSettings(
  userId: number,
): Promise<SettingsResult> {
  const result = await apiGet<NotificationSettings>(
    `/api/v1/users/${userId}/notification-settings`,
  );

  if (!result.ok) {
    console.warn("알림 설정을 받지 못했습니다:", result.reason);
    return { ok: false };
  }

  return { ok: true, settings: result.data };
}

/**
 * 알림 설정을 저장한다.
 *
 * ⚠️ 일곱 개를 전부 보내야 한다. 일부만 보내면 서버가 400 을 준다.
 *    부분 갱신을 허용하면 "안 보낸 값" 과 "false" 를 구분할 수 없기 때문이다.
 */
export async function updateNotificationSettings(
  userId: number,
  settings: NotificationSettings,
): Promise<boolean> {
  const result = await apiPut<NotificationSettings>(
    `/api/v1/users/${userId}/notification-settings`,
    settings,
  );

  if (!result.ok) {
    console.warn("알림 설정 저장에 실패했습니다:", result.reason);
    return false;
  }

  return true;
}
