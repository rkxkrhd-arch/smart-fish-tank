import { ChartPoint, Nh3Level, Nh3Point } from "@/constants/graph-mock";
import {
  AmmoniaLevel,
  GraphHistory,
  GraphInterval,
} from "@/lib/api/graph";

/**
 * 서버 응답을 차트 컴포넌트가 받는 형태로 옮긴다.
 *
 * 차트 쪽(TrendLineChart · AmmoniaChart)은 목업 시절 타입을 그대로 쓴다.
 * 여기서만 변환하면 차트 컴포넌트를 건드릴 일이 없다.
 */

/** x축 라벨을 몇 칸마다 표시할지. 전부 찍으면 글자가 겹친다. */
const ANCHOR_STEP = 6;

const LEVEL_LABEL: Record<AmmoniaLevel, Nh3Level> = {
  SAFE: "정상",
  ALERT: "주의",
  ALARM: "경고",
  TOXIC: "위험",
};

function axisLabel(iso: string, interval: GraphInterval): string {
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return "";

  if (interval === "HOUR") {
    return `${String(d.getHours()).padStart(2, "0")}:00`;
  }
  return `${d.getMonth() + 1}/${d.getDate()}`;
}

/**
 * 마지막 점은 "지금", 그 앞은 ANCHOR_STEP 칸마다 시각을 표시한다.
 * 나머지는 상대 위치(-3 같은)로 두어 축이 빽빽해지지 않게 한다.
 */
function withAnchors<T extends { bucketStart: string }>(
  points: T[],
  interval: GraphInterval,
): { label: string; isAnchor: boolean }[] {
  const n = points.length;
  // 점이 몇 개 없으면 전부 시각을 적어준다. 이때는 겹칠 일이 없고,
  // "-1" 같은 상대 라벨만 남으면 언제 값인지 알 수 없다.
  const step = n <= ANCHOR_STEP ? 1 : ANCHOR_STEP;

  return points.map((p, i) => {
    const offset = n - 1 - i;
    if (offset === 0) return { label: "현재", isAnchor: true };

    const isAnchor = i === 0 || offset % step === 0;
    return {
      label: isAnchor ? axisLabel(p.bucketStart, interval) : `-${offset}`,
      isAnchor,
    };
  });
}

/** 수온·pH 처럼 연속값인 지표. 버킷 평균을 점으로 쓴다. */
export function toChartPoints(
  history: GraphHistory | undefined,
  interval: GraphInterval,
): ChartPoint[] {
  if (!history) return [];

  // avg 가 없는 버킷은 그릴 값이 없다. 0으로 채우면 "수온 0도" 가 되어 거짓말이 된다.
  const points = history.points.filter((p) => p.avg !== null);
  const labels = withAnchors(points, interval);

  return points.map((p, i) => ({
    label: labels[i].label,
    isAnchor: labels[i].isAnchor,
    value: Number(p.avg),
  }));
}

/** 암모니아는 등급형이다. 버킷마다 가장 나빴던 등급이 온다. */
export function toAmmoniaPoints(
  history: GraphHistory | undefined,
  interval: GraphInterval,
): Nh3Point[] {
  if (!history) return [];

  const points = history.points.filter((p) => p.level !== null);
  const labels = withAnchors(points, interval);

  return points.map((p, i) => ({
    label: labels[i].label,
    isAnchor: labels[i].isAnchor,
    level: LEVEL_LABEL[p.level as AmmoniaLevel],
  }));
}

/** 소수 자리수를 지표마다 맞춘다. 수온 24.4923 을 그대로 띄우면 읽기 어렵다. */
export function formatStat(value: number | null, digits: number): string {
  return value === null ? "—" : value.toFixed(digits);
}

export function ammoniaLevelLabel(level: AmmoniaLevel | null): Nh3Level | "—" {
  return level === null ? "—" : LEVEL_LABEL[level];
}
