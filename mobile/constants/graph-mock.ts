import { colors } from "@/constants/theme";

export type MetricId = "temp" | "ph" | "nh3" | "activity";
export type ContinuousMetricId = "temp" | "ph" | "activity";
export type RangeId = "hour" | "day";

/**
 * 차트 점 하나.
 *
 * `value` 는 그 칸의 평균이고 선·막대가 그것으로 그려진다. `min`·`max`·`count`·`at` 은
 * **터치 툴팁 전용**이다 (S15P11E205-273).
 *
 * 🔴 서버는 이 넷을 처음부터 내려주고 있었다(`GraphPoint`). 화면이 `avg` 만 쓰고 나머지를
 * 버리는 바람에 "그 시간의 최저·최고" 를 볼 방법이 없었을 뿐이다 — 추가 요청이 필요 없다.
 *
 * 목업에는 이 넷이 없다. 그래서 전부 옵셔널이고, 없으면 툴팁이 평균만 보여준다.
 */
export type ChartPoint = {
  label: string;
  value: number;
  isAnchor?: boolean;
  /** 그 칸의 최저. 서버 `GraphPoint.min` */
  min?: number;
  /** 그 칸의 최고. 서버 `GraphPoint.max` */
  max?: number;
  /** 그 칸의 표본 수. 5초 주기면 1시간에 720이 정상이다 */
  count?: number;
  /** 툴팁 머리에 쓸 시각. 축 라벨은 "-3" 같은 상대 표기라 그대로 쓸 수 없다 */
  at?: string;
};

export type MetricSeries = {
  title: string;
  unit: string;
  max: number;
  avg: number;
  min: number;
  aiSummary: string;
  hour: ChartPoint[];
  day: ChartPoint[];
};

export type Nh3Level = "정상" | "주의" | "경고" | "위험";
export type Nh3Point = {
  label: string;
  level: Nh3Level;
  isAnchor?: boolean;
  /** x축을 눌렀을 때 보여줄 그 칸의 시각("8/5 21:00"). 목업에는 없다. */
  at?: string;
};

export type Nh3Series = {
  hourTitle: string;
  dayTitle: string;
  aiSummary: string;
  currentLevel: Nh3Level;
  worstLevel: Nh3Level;
  alertCount: number;
  hour: Nh3Point[];
  day: Nh3Point[];
};

const HOUR_ANCHORS = [
  "18:40", "19:40", "20:40", "21:40", "22:40", "23:40",
  "00:40", "01:40", "02:40", "03:40", "04:40", "05:40",
  "06:40", "07:40", "08:40", "09:40", "10:40", "11:40",
  "12:40", "13:40", "14:40", "15:40", "16:40", "17:40",
];

const DAY_ANCHORS = [
  "7/6", "7/7", "7/8", "7/9", "7/10", "7/11",
  "7/12", "7/13", "7/14", "7/15", "7/16", "7/17",
  "7/18", "7/19", "7/20", "7/21", "7/22", "7/23",
  "7/24", "7/25", "7/26", "7/27", "7/28", "7/29",
];

const ANCHOR_STEP = 6;

function buildAxisLabels(
  anchors: string[],
  nowText: string
): { text: string; isAnchor: boolean }[] {
  const n = anchors.length;
  return anchors.map((anchorText, i) => {
    const offset = n - 1 - i;
    if (offset === 0) return { text: nowText, isAnchor: true };
    const isAnchor = i === 0 || offset % ANCHOR_STEP === 0;
    return { text: isAnchor ? anchorText : `-${offset}`, isAnchor };
  });
}

function withLabels(
  labels: { text: string; isAnchor: boolean }[],
  values: number[]
): ChartPoint[] {
  return values.map((value, i) => ({
    label: labels[i].text,
    isAnchor: labels[i].isAnchor,
    value,
  }));
}

function withLevelLabels(
  labels: { text: string; isAnchor: boolean }[],
  levels: Nh3Level[]
): Nh3Point[] {
  return levels.map((level, i) => ({
    label: labels[i].text,
    isAnchor: labels[i].isAnchor,
    level,
  }));
}

const HOUR_AXIS = buildAxisLabels(HOUR_ANCHORS, "지금");
const DAY_AXIS = buildAxisLabels(DAY_ANCHORS, "오늘");

function wave(base: number, amp: number, n: number, seed = 0) {
  return Array.from({ length: n }, (_, i) =>
    Number((base + amp * Math.sin((i + seed) / 3.2)).toFixed(2))
  );
}

export const GRAPH_TABS: { id: MetricId; label: string }[] = [
  { id: "temp", label: "수온" },
  { id: "ph", label: "pH" },
  { id: "nh3", label: "암모니아" },
  { id: "activity", label: "활동량" },
];

export const METRIC_SERIES: Record<ContinuousMetricId, MetricSeries> = {
  temp: {
    title: "최근 수온 추이",
    unit: "°C",
    max: 26.4,
    avg: 25.6,
    min: 24.3,
    aiSummary:
      "최근 24시간 평균 수온은 25.6°C로 안정적입니다. 14:32경 26.1°C까지 올라 냉각팬이 자동 작동했고, 이후 정상범위로 복귀했습니다.",
    hour: withLabels(HOUR_AXIS, wave(25.3, 1.0, 24)),
    day: withLabels(DAY_AXIS, wave(25.4, 0.9, 24, 5)),
  },

  ph: {
    title: "최근 pH 추이",
    unit: "",
    max: 8.3,
    avg: 8.1,
    min: 7.8,
    aiSummary:
      "최근 24시간 평균 pH는 8.1로 어항 생물에 적합한 범위입니다. 급격한 변동 없이 안정적인 추이를 보이고 있습니다.",
    hour: withLabels(HOUR_AXIS, wave(8.05, 0.22, 24, 1)),
    day: withLabels(DAY_AXIS, wave(8.05, 0.2, 24, 3)),
  },

  activity: {
    title: "최근 활동량 추이",
    unit: "%",
    max: 88,
    avg: 54,
    min: 12,
    aiSummary:
      "야간(00시~06시) 활동량이 평소보다 낮아 휴식 패턴이 정상적으로 나타나고 있습니다. 급여 시간 전후로 활동량이 뚜렷하게 증가했습니다.",
    hour: withLabels(
      HOUR_AXIS,
      [42, 38, 30, 18, 12, 15, 20, 28, 45, 62, 70, 58, 50, 46, 55, 68, 74, 80, 88, 76, 64, 52, 40, 44]
    ),
    day: withLabels(DAY_AXIS, wave(50, 18, 24, 2).map(Math.round)),
  },
};

export const NH3_LEVELS: { level: Nh3Level; color: string }[] = [
  { level: "정상", color: colors.nh3Normal },
  { level: "주의", color: colors.nh3Caution },
  { level: "경고", color: colors.nh3Warning },
  { level: "위험", color: colors.nh3Danger },
];

export function nh3LevelIndex(level: Nh3Level): number {
  return NH3_LEVELS.findIndex((z) => z.level === level);
}

export function nh3ColorFor(level: Nh3Level): string {
  return NH3_LEVELS[nh3LevelIndex(level)].color;
}

const NH3_HOUR_LEVELS: Nh3Level[] = [
  "정상", "정상", "정상", "정상", "주의", "정상",
  "정상", "정상", "정상", "정상", "정상", "정상",
  "정상", "정상", "정상", "정상", "정상", "정상",
  "정상", "정상", "정상", "정상", "정상", "정상",
];

const NH3_DAY_LEVELS: Nh3Level[] = [
  "정상", "정상", "정상", "정상", "정상", "정상",
  "정상", "정상", "주의", "정상", "정상", "정상",
  "정상", "정상", "정상", "정상", "정상", "정상",
  "정상", "정상", "정상", "정상", "정상", "정상",
];

export const NH3_SERIES: Nh3Series = {
  hourTitle: "시간별 최고 위험 단계",
  dayTitle: "일별 최고 위험 단계",
  aiSummary:
    "22:10경 암모니아 수치가 순간적으로 '주의' 단계까지 올라갔으나 곧바로 정상 범위로 돌아왔습니다. 그 외 시간대는 안정적인 정상 범위를 유지했습니다.",
  currentLevel: "정상",
  worstLevel: "주의",
  alertCount: 1,
  hour: withLevelLabels(HOUR_AXIS, NH3_HOUR_LEVELS),
  day: withLevelLabels(DAY_AXIS, NH3_DAY_LEVELS),
};
