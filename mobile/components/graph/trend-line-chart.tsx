import { useWindowDimensions } from "react-native";
import { LineChart } from "react-native-gifted-charts";

import { PointTooltip, TOOLTIP_WIDTH } from "@/components/graph/point-tooltip";
import { colors } from "@/constants/theme";
import { ChartPoint } from "@/constants/graph-mock";
import {
  CARD_PADDING,
  chartHeights,
  POINT_SPACING,
  SCREEN_PADDING,
  Y_AXIS_WIDTH,
} from "@/constants/graph-layout";

const SECTIONS = 4;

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
}: {
  points: ChartPoint[];
  unit: string;
  height: number;
  /** 값·축 라벨 소수 자리수. 서버 원값은 24.4923 처럼 길다. */
  digits?: number;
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

  const data = points.map((p) => ({
    value: p.value,
    label: p.label,
    // 🔴 원본 점을 그대로 실어 둔다. pointerConfig 의 pointerLabelComponent 는 이 배열의
    //    항목만 받으므로, 여기에 안 넣으면 최저·최고를 말풍선에서 꺼낼 방법이 없다.
    point: p,
    hideDataPoint: !p.isAnchor,
    dataPointColor: colors.chartLine,
    dataPointRadius: 3,
    dataPointText: p.isAnchor ? `${p.value.toFixed(digits)}${unit}` : undefined,
    textColor: colors.text,
    textFontSize: 10,
    textShiftY: -8,
    labelTextStyle: p.isAnchor
      ? { color: colors.text, fontSize: 10, fontFamily: "Pretendard-SemiBold" }
      : undefined,
  }));

  return (
    <LineChart
      data={data}
      width={viewportWidth}
      yAxisLabelWidth={Y_AXIS_WIDTH}
      height={plotHeight}
      overflowTop={20}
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
      yAxisTextStyle={{ color: colors.text, fontSize: 10 }}
      xAxisLabelTextStyle={{ color: colors.text, fontSize: 10 }}
      yAxisColor={colors.text}
      xAxisColor={colors.text}
      yAxisLabelSuffix={unit}
      scrollToEnd
      showScrollIndicator
      nestedScrollEnabled
      /**
       * 짚으면 그 칸의 최고·평균·최저를 보여준다 (S15P11E205-273).
       *
       * 🔴 `activatePointersOnLongPress` 를 켜지 않는다. 차트가 가로 ScrollView 안에 있어서
       *    짧은 탭을 포인터가 먹으면 스크롤이 막히지만, 길게 눌러야만 뜨면 사용자가
       *    기능이 있는지 모른다. gifted-charts 의 기본 동작(누른 채 끌기)이 둘을 만족한다.
       *
       * `persistPointer` 를 끈 것은 손을 떼면 말풍선이 사라지게 하려는 것이다 — 남겨 두면
       * 다음에 탭을 옮겼을 때 이전 지표의 값이 잠깐 보인다.
       */
      pointerConfig={{
        pointerStripHeight: plotHeight,
        pointerStripColor: colors.border,
        pointerStripWidth: 1,
        pointerColor: colors.chartLine,
        radius: 4,
        pointerLabelWidth: TOOLTIP_WIDTH,
        pointerLabelHeight: 62,
        // 말풍선을 손가락 위쪽에 띄운다. 아래로 두면 손에 가려 읽을 수 없다.
        shiftPointerLabelY: -8,
        autoAdjustPointerLabelPosition: true,
        persistPointer: false,
        pointerLabelComponent: (items: { point?: ChartPoint }[]) => {
          const point = items?.[0]?.point;
          if (!point) return null;
          return <PointTooltip point={point} unit={unit} digits={digits} />;
        },
      }}
    />
  );
}
