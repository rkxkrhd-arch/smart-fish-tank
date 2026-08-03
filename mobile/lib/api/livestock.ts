import { apiDelete, apiGet, apiPatch, apiPost } from "@/lib/api-client";

/**
 * 내 어항에 등록된 생물 한 줄.
 *
 * 온보딩에서 고른 어종이 그대로 들어있다.
 * commonName은 서버 도감(marine_species)의 이름이라 앱이 가공하지 않는다.
 */
export type Livestock = {
  livestockId: number;
  speciesId: number;
  commonName: string;
  nickname: string | null;
  quantity: number;
};

export type LivestockResult =
  | { ok: true; items: Livestock[] }
  | { ok: false };

/**
 * 내 어항 생물 목록.
 *
 * ⚠️ tankId는 반드시 myTankId를 쓴다. sensorTankId(하드웨어 어항)를 넣으면
 *    내가 입력한 어종이 아니라 실제 어항 데이터를 보게 된다.
 */
export async function getLivestock(
  userId: number,
  tankId: number,
): Promise<LivestockResult> {
  const result = await apiGet<Livestock[]>(
    `/api/v1/tanks/${tankId}/livestock`,
    { headers: { "X-User-Id": String(userId) } },
  );

  if (!result.ok) {
    console.warn("어항 생물 목록을 받지 못했습니다:", result.reason);
    return { ok: false };
  }

  return { ok: true, items: result.data };
}

// ------------------------------------------------------------------ 등록·수정·삭제

/**
 * 어항 정보 저장은 사용자가 버튼을 누르고 기다리는 동작이다.
 * 기본값 2초는 스플래시에서 쓰는 조회용이라 기준이 다르다 — 서버는 저장했는데
 * 앱만 끊기면 "실패했다" 고 띄운 뒤 목록에는 반영돼 있는 상태가 된다.
 */
const MUTATION_TIMEOUT_MS = 8000;

/**
 * 어종 등록.
 *
 * `speciesId` 는 서버 도감(`GET /api/v1/species`)에서 받은 값이어야 한다.
 * 환경마다 AUTO_INCREMENT 가 달라 앱에 박을 수 없다(lib/api/species.ts 참고).
 *
 * `quantity` 는 1 이상이다. 서버가 `@Min(1)` 로 막고 400 을 준다.
 */
export async function createLivestock(
  userId: number,
  tankId: number,
  speciesId: number,
  quantity: number,
): Promise<boolean> {
  const result = await apiPost<Livestock>(
    `/api/v1/tanks/${tankId}/livestock`,
    { speciesId, quantity },
    { headers: { "X-User-Id": String(userId) }, timeoutMs: MUTATION_TIMEOUT_MS },
  );

  if (!result.ok) {
    console.warn("어종 등록에 실패했습니다:", result.reason);
    return false;
  }

  return true;
}

/**
 * 마리수 수정.
 *
 * 🔴 어종(`speciesId`)은 바꿀 수 없다. 서버 `LivestockUpdateRequest` 에 그 필드가 없다 —
 *    "다른 종으로 바꾸는 것" 은 기존 생물을 삭제하고 새로 등록하는 것이 맞다는 판단이다.
 *    화면에서 어종을 바꾸면 삭제 후 등록으로 처리한다(tank-info.tsx 의 save 참고).
 */
export async function updateLivestock(
  userId: number,
  tankId: number,
  livestockId: number,
  quantity: number,
): Promise<boolean> {
  const result = await apiPatch<Livestock>(
    `/api/v1/tanks/${tankId}/livestock/${livestockId}`,
    { quantity },
    { headers: { "X-User-Id": String(userId) }, timeoutMs: MUTATION_TIMEOUT_MS },
  );

  if (!result.ok) {
    console.warn("어종 수정에 실패했습니다:", result.reason);
    return false;
  }

  return true;
}

/** 어종 삭제. */
export async function deleteLivestock(
  userId: number,
  tankId: number,
  livestockId: number,
): Promise<boolean> {
  const result = await apiDelete<void>(
    `/api/v1/tanks/${tankId}/livestock/${livestockId}`,
    { headers: { "X-User-Id": String(userId) }, timeoutMs: MUTATION_TIMEOUT_MS },
  );

  if (!result.ok) {
    console.warn("어종 삭제에 실패했습니다:", result.reason);
    return false;
  }

  return true;
}
