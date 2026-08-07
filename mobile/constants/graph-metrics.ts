import { colors } from "@/constants/theme";

/**
 * 그래프 화면이 쓰는 지표 정의.
 *
 * 🔴 예전에는 `graph-mock.ts` 였다. 목업 시절의 가짜 배열(`wave()` 로 만든 24개 값,
 *    "14:32경 26.1°C까지 올라" 같은 지어낸 AI 문장)과 **지금도 쓰는 타입·색·제목**이
 *    한 파일에 섞여 있어서, 화면을 고칠 때마다 어느 쪽이 살아 있는 코드인지 매번
 *    다시 확인해야 했다. 목업은 지웠고 여기 남은 건 전부 실제로 쓰인다.
 *
 * 단위·소수 자리수도 여기 하나로 모았다. 전에는 화면(`STAT_UNIT`·`STAT_DIGITS`)과
 * 이 파일(`MetricSeries.unit`)에 따로 있어서 두 곳이 서로 다른 답을 할 수 있었다.
 */

export type MetricId = "temp" | "ph" | "nh3" | "activity";
export type RangeId = "hour" | "day";

/**
 * 차트 점 하나.
 *
 * `value` 는 그 칸의 평균이고 선·막대가 그것으로 그려진다. `min`·`max`·`count`·`at` 은
 * **터치 툴팁 전용**이다 (S15P11E205-273).
 *
 * 🔴 서버는 이 넷을 처음부터 내려주고 있었다(`GraphPoint`). 화면이 `avg` 만 쓰고 나머지를
 * 버리는 바람에 "그 시간의 최저·최고" 를 볼 방법이 없었을 뿐이다 — 추가 요청이 필요 없다.
 */
export type ChartPoint = {
  label: string;
  value: number;
  /** 눈금이 되는 칸인가. x축에 시각을 적고 값 라벨을 붙이는 자리다 */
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

export type Nh3Level = "정상" | "주의" | "경고" | "위험";

export type Nh3Point = {
  label: string;
  level: Nh3Level;
  isAnchor?: boolean;
  /** x축을 눌렀을 때 보여줄 그 칸의 시각("8/5 21:00") */
  at?: string;
};

type MetricSpec = {
  /** 탭에 쓰는 짧은 이름 */
  label: string;
  /**
   * 차트 제목.
   *
   * 구간마다 제목이 달라지는 지표가 있어서(암모니아는 "시간별/일별 최고 위험 단계")
   * 둘 다 적는다. 나머지는 같은 문장을 두 번 쓴다 — 화면에서 분기하지 않으려는 값이다.
   */
  titles: Record<RangeId, string>;
  /** 값에 붙는 단위. 없으면 "" */
  unit: string;
  /**
   * 값을 글로 쓸 때의 소수 자리수(통계 바·터치 값 줄).
   *
   * ⚠️ **y축 눈금은 이걸 쓰지 않는다.** 눈금 자리수는 눈금 간격에서 나온다
   *    (`graph-layout.ts` 의 `decimalsFor`) — 간격이 0.5 인데 "24.00" 을 찍으면
   *    40dp 축 칸을 넘겨 글자가 잘린다.
   */
  digits: number;
};

/** 탭에 놓는 순서. 배열 순서가 곧 화면 순서다. */
const METRIC_ORDER: MetricId[] = ["temp", "ph", "nh3", "activity"];

export const METRICS: Record<MetricId, MetricSpec> = {
  temp: {
    label: "수온",
    titles: { hour: "최근 수온 추이", day: "최근 수온 추이" },
    unit: "°C",
    digits: 2,
  },

  ph: {
    label: "pH",
    // pH 는 단위가 없는 값이다. "8.1pH" 같은 표기는 쓰지 않는다.
    titles: { hour: "최근 pH 추이", day: "최근 pH 추이" },
    unit: "",
    digits: 2,
  },

  nh3: {
    label: "암모니아",
    titles: { hour: "시간별 최고 위험 단계", day: "일별 최고 위험 단계" },
    // 등급형이라 숫자로 쓰는 자리가 없다. 값 줄은 "주의" 처럼 등급 이름만 띄운다.
    unit: "",
    digits: 0,
  },

  activity: {
    label: "활동량",
    titles: { hour: "최근 활동량 추이", day: "최근 활동량 추이" },
    /**
     * ⚠️ `%` 는 **아직 확정된 척도가 아니다.** 의도된 범위는 0~100 이지만 변환 기준이
     * 미정이고(`AiVisionPayload.activityLevel`) DB 의 옛 행은 0~9 였다.
     */
    unit: "%",
    // `vision_result.activity_level` 이 INT 라 소수점이 없다. "54.0%" 를 띄우면
    // 0.1 단위로 측정되는 값처럼 보인다.
    digits: 0,
  },
};

/**
 * 이 지표를 글로 쓸 때 구별할 수 있는 가장 작은 차이. 2자리면 0.01 이다.
 *
 * y축이 이보다 더 확대되지 않게 막는 데 쓴다(`trendYScale` 의 `minStep`) —
 * 값 줄이 전부 "8.00" 이라고 말하는데 그래프만 출렁이면 둘이 다른 말을 한다.
 */
export function displayResolution(metric: MetricId): number {
  return Math.pow(10, -METRICS[metric].digits);
}

export const GRAPH_TABS: { id: MetricId; label: string }[] = METRIC_ORDER.map(
  (id) => ({ id, label: METRICS[id].label }),
);

/** 낮은 단계부터. 암모니아 차트가 이 순서로 아래에서 위로 띠를 쌓는다. */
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
