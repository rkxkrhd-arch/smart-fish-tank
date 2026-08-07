import { useWindowDimensions } from "react-native";
import { LineChart } from "react-native-gifted-charts";

import { XAxisLabelButton } from "@/components/graph/x-axis-label-button";
import { colors } from "@/constants/theme";
import { ChartPoint } from "@/constants/graph-mock";
import {
  CARD_PADDING,
  chartHeights,
  CHART_OVERFLOW_TOP,
  CHART_SECTIONS,
  POINT_SPACING,
  SCREEN_PADDING,
  Y_AXIS_WIDTH,
} from "@/constants/graph-layout";

/** 칸 수의 정본은 graph-layout 이다 — plot 높이를 이 값의 배수로 맞추기 때문이다. */
const SECTIONS = CHART_SECTIONS;

/** 눈금 간격으로 쓸 만한 값들. 3.7 같은 간격은 축을 읽기 어렵게 만든다. */
const NICE_STEPS = [1, 2, 2.5, 5, 10];

/** raw 이상인 눈금 후보들을 작은 것부터. 3.7 같은 간격은 축을 읽기 어렵게 만든다. */
function stepCandidates(raw: number): number[] {
  const exp = Math.floor(Math.log10(raw));
  return [exp, exp + 1, exp + 2].flatMap((e) =>
    NICE_STEPS.map((s) => s * Math.pow(10, e)),
  );
}

/**
 * 데이터 범위에 맞춰 y축을 잡는다.
 *
 * 기본값은 0부터 그리는데, 수온 24~26 · pH 8.2 처럼 0에서 먼 값은
 * 선이 위쪽에 눌려붙어 변화가 안 보인다. 실제 최소·최대 주변만 보여준다.
 *
 * 눈금 간격은 "최소·최대가 SECTIONS 칸 안에 들어가는 가장 작은 값"으로 고른다.
 * 간격부터 정하고 칸을 채우면 남는 위쪽 여백이 커진다(수온 24~27 인데 축이 32까지).
 */
function yScale(values: number[], digits: number) {
  const lo = Math.min(...values);
  const hi = Math.max(...values);

  // 점이 하나뿐이거나 값이 전부 같으면 나눌 폭이 없다. 자리수에 맞춰 임의 폭을 준다.
  const span = hi - lo || Math.pow(10, -digits) * 10;

  const candidates = stepCandidates(span / SECTIONS);
  const step =
    candidates.find(
      (s) => Math.ceil(hi / s) - Math.floor(lo / s) <= SECTIONS,
    ) ?? candidates[candidates.length - 1];

  const base = Math.floor(lo / step) * step;

  return { base, step, range: step * SECTIONS };
}

export function TrendLineChart({
  points,
  unit,
  height,
  digits = 1,
  selectedIndex,
  onSelect,
}: {
  points: ChartPoint[];
  unit: string;
  height: number;
  /** 값·축 라벨 소수 자리수. 서버 원값은 24.4923 처럼 길다. */
  digits?: number;
  /**
   * 지금 고른 칸의 **인덱스**. 없으면 `null`.
   *
   * 🔴 라벨로 맞추지 않는다 — 일 단위에서는 같은 시각 문자열이 여러 날에 나올 수 있어
   *    엉뚱한 칸이 같이 선택된 것처럼 보인다.
   */
  selectedIndex: number | null;
  onSelect: (index: number, point: ChartPoint) => void;
}) {
  const { width } = useWindowDimensions();
  const viewportWidth = width - SCREEN_PADDING - CARD_PADDING - Y_AXIS_WIDTH;
  const { plotHeight } = chartHeights(height);

  const { base, step, range } = yScale(
    points.map((p) => p.value),
    digits,
  );

  const axisLabels = Array.from({ length: SECTIONS + 1 }, (_, i) =>
    (base + step * i).toFixed(digits),
  );

  const data = points.map((p, i) => ({
    value: p.value,
    label: p.label,
    hideDataPoint: !p.isAnchor && i !== selectedIndex,
    // 고른 칸은 점을 크게 띄운다 — 아래 라벨만 색이 바뀌면 그래프의 어느 지점인지 눈이 못 찾는다.
    dataPointColor: colors.chartLine,
    dataPointRadius: i === selectedIndex ? 5 : 3,
    dataPointText: p.isAnchor ? `${p.value.toFixed(digits)}${unit}` : undefined,
    textColor: colors.text,
    textFontSize: 10,
    textShiftY: -8,
    // 🔴 x축 라벨을 눌러서 값을 고른다. 그래프 면을 누르는 방식은 가로 스크롤을 먹는다
    //    (`XAxisLabelButton` 주석).
    labelComponent: () => (
      <XAxisLabelButton
        label={p.label}
        isAnchor={p.isAnchor}
        selected={i === selectedIndex}
        onPress={() => onSelect(i, p)}
      />
    ),
  }));

  return (
    <LineChart
      data={data}
      width={viewportWidth}
      yAxisLabelWidth={Y_AXIS_WIDTH}
      height={plotHeight}
      overflowTop={CHART_OVERFLOW_TOP}
      spacing={POINT_SPACING}
      initialSpacing={12}
      endSpacing={20}
      thickness={2.5}
      color={colors.chartLine}
      curved
      areaChart
      startFillColor={colors.chartLine}
      endFillColor={colors.chartLine}
      startOpacity={0.18}
      endOpacity={0}
      showVerticalLines
      verticalLinesColor={colors.border}
      verticalLinesThickness={1}
      verticalLinesUptoDataPoint
      rulesType="solid"
      rulesColor={colors.border}
      noOfSections={SECTIONS}
      yAxisOffset={base}
      maxValue={range}
      stepValue={step}
      yAxisLabelTexts={axisLabels}
      yAxisTextStyle={{
        color: colors.text,
        fontSize: 10,
        fontFamily: "Pretendard-Bold",
      }}
      /*
       * 실제 x축 글자는 `labelComponent`(XAxisLabelButton)가 그린다. 이 값은 그 자리가
       * 비었을 때만 쓰이는 대비책이라, 굵기를 같이 올려 두 경로가 갈라지지 않게 한다.
       */
      xAxisLabelTextStyle={{
        color: colors.text,
        fontSize: 10,
        fontFamily: "Pretendard-Bold",
      }}
      yAxisColor={colors.text}
      xAxisColor={colors.text}
      yAxisLabelSuffix={unit}
      scrollToEnd
      showScrollIndicator
      nestedScrollEnabled
      /*
       * 🔴 `pointerConfig` 를 쓰지 않는다 (S15P11E205-276).
       *
       * 값을 보여주던 방법이지만(S15P11E205-273) 누른 채 끌기를 가져가서 **가로 스크롤을
       * 막았다** — 차트가 가로 ScrollView 안이라 둘이 같은 제스처를 놓고 다툰다.
       * 지금은 x축 라벨의 짧은 탭으로 고르고 값은 차트 위 고정 줄에 뜬다
       * (`PointDetailBar`). 되살리지 마라 — 스크롤이 다시 막힌다.
       */
    />
  );
}
