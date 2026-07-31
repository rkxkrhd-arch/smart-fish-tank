import { Status } from "@/constants/theme";

// 실제로는 GET /tanks/{tankId}/livestock 응답으로 대체될 값.
// more-mock.ts의 TANK_STATS(14마리·3종)/SPECIES_CHIPS와 맞춰뒀다.
export type LivestockItem = {
  id: string;
  name: string;
  count: number;
};

export const CURRENT_LIVESTOCK: LivestockItem[] = [
  { id: "guppy", name: "구피", count: 7 },
  { id: "neon-tetra", name: "네온테트라", count: 5 },
  { id: "betta", name: "베타", count: 2 },
];

// 실제로는 GET /species 응답(marine_species/淡水 레퍼런스)으로 대체될 값.
// isFinNipper/isTerritorial/preysOnSmallFish/isSchooling은 LLM 또는 도감 속성이
// getCohabitationResult 점수 계산에 반영되는 방식을 보여주기 위한 목업 플래그.
export type CandidateSpecies = {
  id: string;
  name: string;
  note: string;
  baseScore: number;
  isFinNipper: boolean;
  isTerritorial: boolean;
  preysOnSmallFish: boolean;
  isSchooling: boolean;
};

export const CANDIDATE_SPECIES: CandidateSpecies[] = [
  { id: "corydoras", name: "코리도라스", note: "바닥 청소부, 온순한 편", baseScore: 88, isFinNipper: false, isTerritorial: false, preysOnSmallFish: false, isSchooling: true },
  { id: "otocinclus", name: "오토싱클러스", note: "조류 제거용 청소어", baseScore: 90, isFinNipper: false, isTerritorial: false, preysOnSmallFish: false, isSchooling: true },
  { id: "platy", name: "플래티", note: "온순한 난태생 어종", baseScore: 85, isFinNipper: false, isTerritorial: false, preysOnSmallFish: false, isSchooling: false },
  { id: "molly", name: "몰리", note: "온순, 약알칼리성 수질 선호", baseScore: 80, isFinNipper: false, isTerritorial: false, preysOnSmallFish: false, isSchooling: false },
  { id: "pearl-gourami", name: "펄구라미", note: "영역성이 있는 중형종", baseScore: 60, isFinNipper: false, isTerritorial: true, preysOnSmallFish: false, isSchooling: false },
  { id: "angelfish", name: "엔젤피시", note: "성체가 되면 소형어 포식 위험", baseScore: 55, isFinNipper: false, isTerritorial: true, preysOnSmallFish: true, isSchooling: false },
  { id: "tiger-barb", name: "수마트라바브", note: "지느러미를 무는 습성", baseScore: 45, isFinNipper: true, isTerritorial: true, preysOnSmallFish: false, isSchooling: true },
  { id: "red-tail-shark", name: "레드테일샤크", note: "영역성이 매우 강함", baseScore: 38, isFinNipper: false, isTerritorial: true, preysOnSmallFish: false, isSchooling: false },
];

export type PairwiseCompat = {
  targetName: string;
  status: Status;
  reason: string;
};

export type CohabitationResult = {
  status: Status;
  score: number;
  summary: string;
  pairwise: PairwiseCompat[];
  tips: string[];
};

function scoreToStatus(score: number): Status {
  if (score >= 70) return "normal";
  if (score >= 40) return "warning";
  return "danger";
}

// TODO: 백엔드 연동 시 GET /tanks/{tankId}/cohabitation?speciesId= 호출로 교체.
// 아래 로직은 그 응답(점수 + 근거)이 어떤 모양일지 보여주기 위한 목업이다.
export function getCohabitationResult(
  species: CandidateSpecies,
  count: number,
): CohabitationResult {
  let score = species.baseScore;
  const tips: string[] = [];

  if (species.isTerritorial) {
    score -= count > 3 ? 20 : 10;
  }
  if (count > 10) {
    score -= 8;
    tips.push("마릿수가 많아 여과·산소 공급에 여유가 있는지 확인해 주세요.");
  }
  if (species.isSchooling && count < 6) {
    score -= 6;
    tips.push("무리 생활을 하는 어종이라 최소 6마리 이상 함께 넣는 것을 권장합니다.");
  }
  score = Math.max(0, Math.min(100, score));
  const status = scoreToStatus(score);

  const pairwise: PairwiseCompat[] = CURRENT_LIVESTOCK.map((l) => {
    if (species.isFinNipper && l.id === "betta") {
      return {
        targetName: l.name,
        status: "danger",
        reason: `${species.name}는 지느러미를 무는 습성이 있어, 지느러미가 긴 ${l.name}와 함께 두면 상처를 입을 수 있습니다.`,
      };
    }
    if (species.preysOnSmallFish && l.id === "neon-tetra") {
      return {
        targetName: l.name,
        status: "warning",
        reason: `${species.name}가 성어로 자라면 크기 차이로 인해 ${l.name}를 위협할 수 있습니다.`,
      };
    }
    if (species.isTerritorial && l.id === "betta") {
      return {
        targetName: l.name,
        status: "warning",
        reason: `두 어종 모두 영역성이 있어 합사 초기에 서로를 견제할 수 있습니다.`,
      };
    }
    return {
      targetName: l.name,
      status: "normal",
      reason: `${l.name}와 활동 영역·습성이 크게 겹치지 않아 무난하게 지낼 수 있습니다.`,
    };
  });

  const summary =
    status === "normal"
      ? `${species.name} ${count}마리는 현재 어항 구성과 궁합이 좋은 편이에요. 큰 문제 없이 합사할 수 있을 것으로 보입니다.`
      : status === "warning"
        ? `${species.name} ${count}마리는 합사가 가능하지만 몇 가지 주의가 필요해요. 합사 초기에는 관찰을 권장합니다.`
        : `${species.name} ${count}마리는 현재 어항 구성과 충돌 위험이 높아요. 합사를 권장하지 않거나 별도 어항 분리를 고려해 주세요.`;

  return { status, score, summary, pairwise, tips };
}
