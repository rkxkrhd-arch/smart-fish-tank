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
  scientificName: string | null;
  /** 최소 권장 수조 용량(L). 합사 판단에 쓴다. */
  minTankLiter: number | null;
  /** 공격성. 합사 판단에 쓴다. */
  aggression: "PEACEFUL" | "SEMI_AGGRESSIVE" | "AGGRESSIVE" | null;
  /**
   * 도감 설명. **지금 화면에 쓰지 않는다.**
   *
   * 시드 원문이라 `[OATA:MODERATE] 영역성 있음…` 처럼 출처·등급 태그가 앞에 붙어 있어
   * 그대로 보여주면 읽히지 않는다. 쓰려면 태그를 떼는 처리가 먼저다.
   */
  careNote: string | null;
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
