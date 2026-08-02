import { AlertStage } from "@/constants/alert-stage";
import { apiGet, apiPost } from "@/lib/api-client";

/**
 * 알림 한 건.
 *
 * 푸시 payload(`data`)와 같은 키·같은 의미다.
 * 한 개념을 두 이름으로 다루지 않으려고 백엔드와 맞춰뒀다.
 *
 * `value`·`unit` 은 없을 수 있다 — 암모니아는 서수라 화면에 띄울 숫자가 없다.
 */
export type Alert = {
  alertId: number;
  /** TEMPERATURE · PH · AMMONIA · WATER_LEVEL · FEEDING · BEHAVIOR · SENSOR_FAULT · DEVICE_OFFLINE */
  type: string;
  stage: AlertStage;
  direction: "UP" | "DOWN" | null;
  title: string;
  body: string;
  value: string | null;
  unit: string | null;
  read: boolean;
  triggeredAt: string;
};

export type AlertPage = {
  content: Alert[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
  hasNext: boolean;
};

export type AlertListResult = { ok: true; page: AlertPage } | { ok: false };

/** 알림 목록. tankId 는 센서 어항(sensorTankId)을 쓴다. */
export async function getAlerts(
  userId: number,
  tankId: number,
  page = 0,
  size = 20,
): Promise<AlertListResult> {
  const result = await apiGet<AlertPage>(
    `/api/v1/tanks/${tankId}/alerts?page=${page}&size=${size}`,
    { headers: { "X-User-Id": String(userId) } },
  );

  if (!result.ok) {
    console.warn("알림 목록을 받지 못했습니다:", result.reason);
    return { ok: false };
  }

  return { ok: true, page: result.data };
}

/**
 * 안 읽은 개수. 홈 헤더 종 아이콘 배지에 쓴다.
 *
 * 목록을 부르지 않고 개수만 받는다 — 홈에서 알림 50건을 받아올 이유가 없다.
 */
export async function getUnreadCount(
  userId: number,
  tankId: number,
): Promise<number | null> {
  const result = await apiGet<{ unreadCount: number }>(
    `/api/v1/tanks/${tankId}/alerts/unread-count`,
    { headers: { "X-User-Id": String(userId) } },
  );

  if (!result.ok) {
    console.warn("안 읽은 알림 개수를 받지 못했습니다:", result.reason);
    return null;
  }

  return result.data.unreadCount;
}

/** 읽음 처리. 실패해도 화면은 그대로 두고 다음 조회에서 맞춰진다. */
export async function markAlertRead(
  userId: number,
  alertId: number,
): Promise<boolean> {
  const result = await apiPost(`/api/v1/alerts/${alertId}/read`, undefined, {
    headers: { "X-User-Id": String(userId) },
  });

  if (!result.ok) {
    console.warn("읽음 처리에 실패했습니다:", result.reason);
    return false;
  }

  return true;
}
