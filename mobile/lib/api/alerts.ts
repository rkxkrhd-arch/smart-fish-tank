import { AlertStage, AlertType } from "@/constants/alert-stage";
import { apiDelete, apiGet, apiPost } from "@/lib/api-client";

/**
 * 목록·개수·전체확인·전체삭제가 공통으로 받는 카테고리 한정.
 *
 * 🔴 어휘가 응답 `type` 필드와 같다 — 목록에서 받은 값을 그대로 되돌려 보내는 것이
 *    이 파라미터의 정의다. 서버가 모르는 값을 받으면 400 이다(조용히 "전체" 로
 *    떨어뜨리지 않는다. 오타 하나로 "수온만 지우기" 가 "전부 지우기" 가 되니까).
 *
 * `undefined` 는 "전체" 다. 파라미터를 아예 붙이지 않아야 서버가 전체로 본다 —
 * `type=` 처럼 빈 값으로 붙여도 서버가 공백을 전체로 보긴 하지만, 생략이 정본이다.
 */
function withType(path: string, type?: AlertType): string {
  if (!type) return path;
  return `${path}${path.includes("?") ? "&" : "?"}type=${type}`;
}

/**
 * 알림함 조작(전체 확인 · 개별 삭제 · 전체 삭제) 응답.
 *
 * ⚠️ `count` 는 "처리 건수" 지 "배지 감소분" 이 아니다.
 *    전체 확인·전체 삭제는 부른 뒤 배지가 무조건 0 이다.
 *    개별 삭제만 다르다 — 이미 *읽은* 알림을 지워도 count 는 1 이지만
 *    안 읽은 개수는 그대로다. 이 값을 배지에서 그냥 빼면 실제보다 작아진다.
 *
 * `count` 가 0 은 실패가 아니라 "이미 처리된 상태" 다. 셋 다 멱등이다.
 */
export type AlertActionResult = { ok: true; count: number } | { ok: false };

/**
 * 알림함을 바꾸는 요청의 제한 시간.
 *
 * 기본값 2초는 스플래시에서 기다리는 조회용이다. 삭제·읽음은 사용자가 버튼을 누르고
 * 기다리는 동작이라 기준이 다르다 — 서버는 처리했는데 앱만 타임아웃으로 끊기면
 * "실패했다" 고 띄운 뒤 목록에서는 사라져 있는, 가장 헷갈리는 상태가 된다.
 */
const MUTATION_TIMEOUT_MS = 8000;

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

/**
 * 알림 목록. tankId 는 센서 어항(sensorTankId)을 쓴다.
 *
 * 🔴 탭 필터를 클라이언트에서 하지 않고 `type` 으로 서버에 넘긴다.
 *    화면에는 최신 20건만 뜨는데 탭을 클라이언트에서 거르면, 그 20건 중 3건만 보고
 *    "전체 삭제" 를 누른 사용자에게 서버는 그 종류 전부(200건일 수도 있다)를 지운다.
 *    목록과 삭제가 같은 파라미터로 같은 집합을 가리켜야 그 어긋남이 없어진다.
 */
export async function getAlerts(
  userId: number,
  tankId: number,
  type?: AlertType,
  page = 0,
  size = 20,
): Promise<AlertListResult> {
  const result = await apiGet<AlertPage>(
    withType(`/api/v1/tanks/${tankId}/alerts?page=${page}&size=${size}`, type),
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
 *
 * ⚠️ 응답 필드는 `count` 다. `unreadCount` 가 아니다.
 *    "안 읽은" 이라는 한정은 경로(/alerts/unread-count)가 이미 말한다.
 *    (2026-08-03 S15P11E205-234 로 서버가 정본을 `count` 로 확정)
 *
 * 🔴 이 이름이 어긋나면 조용히 실패한다 — undefined 가 들어가서
 *    `badgeCount > 0` 이 false 가 되고 배지가 그냥 안 그려진다.
 *    에러도 로그도 없어서 "알림이 하나도 없다" 와 구별되지 않는다.
 *    실제로 그렇게 9건이 숨어 있었다(2026-08-03).
 */
export async function getUnreadCount(
  userId: number,
  tankId: number,
  type?: AlertType,
): Promise<number | null> {
  const result = await apiGet<{ count: number }>(
    withType(`/api/v1/tanks/${tankId}/alerts/unread-count`, type),
    { headers: { "X-User-Id": String(userId) } },
  );

  if (!result.ok) {
    console.warn("안 읽은 알림 개수를 받지 못했습니다:", result.reason);
    return null;
  }

  // 서버가 계약을 또 바꿔도 배지가 NaN 으로 깨지지 않게 막는다.
  return typeof result.data?.count === "number" ? result.data.count : null;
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

// ------------------------------------------------------------------ 알림함 관리

/**
 * 전체 확인. **지금 고른 탭만** 읽음으로 표시한다(`type` 생략 시 전체).
 *
 * 부른 뒤 그 범위의 안 읽은 개수는 0 이다. 두 번 눌러도 200 이고 두 번째는 count 가 0 이다.
 */
export async function markAllAlertsRead(
  userId: number,
  tankId: number,
  type?: AlertType,
): Promise<AlertActionResult> {
  const result = await apiPost<{ count: number }>(
    withType(`/api/v1/tanks/${tankId}/alerts/read-all`, type),
    undefined,
    {
      headers: { "X-User-Id": String(userId) },
      timeoutMs: MUTATION_TIMEOUT_MS,
    },
  );

  if (!result.ok) {
    console.warn("전체 읽음 처리에 실패했습니다:", result.reason);
    return { ok: false };
  }

  return { ok: true, count: result.data?.count ?? 0 };
}

/**
 * 개별 삭제 — **부른 사용자의 알림함에서만** 사라진다.
 *
 * 서버에서 행이 지워지는 게 아니라 숨겨진다. 같은 어항을 보는 다른 구성원에게는
 * 그대로 남아 있다. 그래도 부른 사용자에게는 되돌릴 수단이 없다.
 *
 * 카테고리를 받지 않는다. 알림 하나를 지목하는 동작이라 탭이 낄 자리가 없다.
 */
export async function deleteAlert(
  userId: number,
  alertId: number,
): Promise<AlertActionResult> {
  const result = await apiDelete<{ count: number }>(`/api/v1/alerts/${alertId}`, {
    headers: { "X-User-Id": String(userId) },
    timeoutMs: MUTATION_TIMEOUT_MS,
  });

  if (!result.ok) {
    console.warn("알림 삭제에 실패했습니다:", result.reason);
    return { ok: false };
  }

  return { ok: true, count: result.data?.count ?? 0 };
}

/**
 * 전체 삭제. **지금 고른 탭만** 지운다(`type` 생략 시 전체).
 *
 * 🔴 목록(GET)과 경로가 같고 메서드만 다르다. 대상 집합을 고르는 문법(`?type`)이
 *    완전히 같아야 하는 동작이라, 목록에 보이는 것과 지워지는 것이 갈라지지 않는다.
 */
export async function deleteAllAlerts(
  userId: number,
  tankId: number,
  type?: AlertType,
): Promise<AlertActionResult> {
  const result = await apiDelete<{ count: number }>(
    withType(`/api/v1/tanks/${tankId}/alerts`, type),
    {
      headers: { "X-User-Id": String(userId) },
      timeoutMs: MUTATION_TIMEOUT_MS,
    },
  );

  if (!result.ok) {
    console.warn("전체 삭제에 실패했습니다:", result.reason);
    return { ok: false };
  }

  return { ok: true, count: result.data?.count ?? 0 };
}
