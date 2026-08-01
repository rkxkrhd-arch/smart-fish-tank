import { apiGet } from "@/lib/api-client";

/**
 * 어종 도감 한 줄.
 *
 * speciesId는 서버 DB의 AUTO_INCREMENT 값이라 환경마다 다르다.
 * (실측: 흰동가리가 EC2에서는 39, 로컬에서는 36)
 * 그래서 앱에 숫자를 박지 않고 매번 받아서 쓴다.
 */
export type Species = {
  speciesId: number;
  commonName: string;
};

export type SpeciesListResult =
  | { ok: true; species: Species[] }
  | { ok: false };

/**
 * 온보딩 어종 선택 목록.
 *
 * 도감은 응답이 크고 급할 것도 없어서 기본 2초보다 넉넉하게 준다.
 * 스플래시와 달리 이 화면은 목록이 없으면 진행 자체가 불가능하다.
 */
export async function getSpeciesList(): Promise<SpeciesListResult> {
  const result = await apiGet<Species[]>("/api/v1/species", {
    timeoutMs: 6000,
  });

  if (!result.ok) {
    console.warn("어종 목록을 받지 못했습니다:", result.reason);
    return { ok: false };
  }

  return { ok: true, species: result.data };
}
