// 내 어항 정보 화면의 편집용 타입.
//
// 어종 목록은 GET /api/v1/species (species-picker-modal.tsx),
// 초기 값은 GET /api/v1/tanks/{myTankId}/livestock (use-livestock.ts) 에서 받는다.
export type FishEntry = { id: string; species: string; count: number };
