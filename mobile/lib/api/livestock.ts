import { apiGet } from "@/lib/api-client";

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
