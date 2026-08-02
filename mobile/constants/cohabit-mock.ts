import { Livestock } from "@/lib/api/livestock";
import { Species } from "@/lib/api/species";
import { AlertStage } from "@/constants/alert-stage";

export type PairwiseCompat = {
  targetName: string;
  stage: AlertStage;
  reason: string;
};

export type CohabitationResult = {
  stage: AlertStage;
  score: number;
  summary: string;
  pairwise: PairwiseCompat[];
  tips: string[];
};

function scoreToStage(score: number): AlertStage {
  if (score >= 70) return "NORMAL";
  if (score >= 40) return "CAUTION";
  return "DANGER";
}

const AGGRESSION_SCORE: Record<string, number> = {
  PEACEFUL: 88,
  SEMI_AGGRESSIVE: 60,
  AGGRESSIVE: 38,
};

/**
 * ⚠️ 임시 판정 로직이다.
 *
 * 백엔드에 GET /tanks/{tankId}/cohabitation 이 생기면 이 함수는 통째로 걷어내고
 * 응답을 그대로 표시한다.
 *
 * 근거는 서버 도감의 실제 값(aggression·minTankLiter)과 실제 내 어항 생물이지만,
 * 점수 계산 자체는 앱이 임의로 만든 것이다.
 */
export function getCohabitationResult(
  species: Species,
  count: number,
  livestock: Livestock[],
  volumeLiter?: number | null,
): CohabitationResult {
  let score = AGGRESSION_SCORE[species.aggression ?? ""] ?? 70;
  const tips: string[] = [];

  if (count > 10) {
    score -= 8;
    tips.push("마릿수가 많아 여과·산소 공급에 여유가 있는지 확인해 주세요.");
  }

  if (
    species.minTankLiter !== null &&
    volumeLiter != null &&
    volumeLiter < species.minTankLiter
  ) {
    score -= 20;
    tips.push(
      `${species.commonName}는 최소 ${species.minTankLiter}L를 권장해요. 현재 수조는 ${volumeLiter}L입니다.`,
    );
  }

  score = Math.max(0, Math.min(100, score));
  const stage = scoreToStage(score);

  const pairwise: PairwiseCompat[] = livestock.map((item) => {
    if (species.aggression === "AGGRESSIVE") {
      return {
        targetName: item.commonName,
        stage: "DANGER",
        reason: `${species.commonName}는 공격성이 강해 ${item.commonName}에게 상처를 입힐 수 있습니다.`,
      };
    }
    if (species.aggression === "SEMI_AGGRESSIVE") {
      return {
        targetName: item.commonName,
        stage: "CAUTION",
        reason: `${species.commonName}는 영역성이 있어 합사 초기에 ${item.commonName}와 서로를 견제할 수 있습니다.`,
      };
    }
    return {
      targetName: item.commonName,
      stage: "NORMAL",
      reason: `${item.commonName}와 활동 영역·습성이 크게 겹치지 않아 무난하게 지낼 수 있습니다.`,
    };
  });

  const summary =
    stage === "NORMAL"
      ? `${species.commonName} ${count}마리는 현재 어항 구성과 궁합이 좋은 편이에요. 큰 문제 없이 합사할 수 있을 것으로 보입니다.`
      : stage === "CAUTION"
        ? `${species.commonName} ${count}마리는 합사가 가능하지만 몇 가지 주의가 필요해요. 합사 초기에는 관찰을 권장합니다.`
        : `${species.commonName} ${count}마리는 현재 어항 구성과 충돌 위험이 높아요. 합사를 권장하지 않거나 별도 어항 분리를 고려해 주세요.`;

  return { stage, score, summary, pairwise, tips };
}
