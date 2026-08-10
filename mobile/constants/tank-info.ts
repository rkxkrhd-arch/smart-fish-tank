// 내 어항 정보 화면의 편집용 타입.
//
// 어종 목록은 GET /api/v1/species (species-picker-modal.tsx),
// 초기 값은 GET /api/v1/tanks/{myTankId}/livestock (use-livestock.ts) 에서 받는다.
/**
 * 🔴 `speciesId` 를 이름과 함께 들고 다닌다. 등록(POST)이 이름이 아니라 id 를 받기 때문이다.
 *    이름으로 도감을 되짚어 id 를 찾는 방식은 쓸 수 없다 — 같은 commonName 이 둘일 수도 있고,
 *    그때 조용히 엉뚱한 종이 등록된다.
 *
 * 아직 어종을 안 고른 줄은 `speciesId` 가 `null` 이다. 그 상태로는 저장할 수 없다.
 */
export type FishEntry = {
  id: string;
  speciesId: number | null;
  species: string;
  count: number;
};
