export type AiBehaviorDetail = {
  title: string;
  desc: string;
  time: string;
  currentLabel: string;
  currentValue: string;
  baselineLabel: string;
  baselineValue: string;
  aiSummary: string;
  recommendations: string[];
};

// id는 notifications-mock.ts의 NotificationItem.id와 대응한다 (category: "ai" 항목만 조회됨).
export const AI_BEHAVIOR_DETAILS: Record<string, AiBehaviorDetail> = {
  "5": {
    title: "활동량 감소 감지",
    desc: "평소보다 활동량이 40% 감소한 것으로 감지되었습니다.",
    time: "오늘 07:40",
    currentLabel: "현재값",
    currentValue: "60%",
    baselineLabel: "평소 대비",
    baselineValue: "90 ~ 110%",
    aiSummary:
      "최근 6시간 동안 평소 대비 활동량이 40% 감소했습니다. 수온·수질은 정상 범위를 유지하고 있어 환경적 요인보다는 개체 컨디션 변화 가능성이 있습니다.",
    recommendations: [
      "사료 반응과 체색 변화를 육안으로 확인해보세요.",
      "12시간 이상 활동량 저하가 지속되면 수의사 상담을 권장합니다.",
    ],
  },
};
