import { useWindowDimensions } from "react-native";
import { LineChart } from "react-native-gifted-charts";

import { XAxisLabelButton } from "@/components/graph/x-axis-label-button";
import { colors } from "@/constants/theme";
import { ChartPoint } from "@/constants/graph-metrics";
import {
  CHART_OVERFLOW_TOP,
  chartHeights,
  chartViewportWidth,
  POINT_SPACING,
  trendYScale,
  Y_AXIS_WIDTH,
  Y_SECTIONS,
  yAxisTexts,
} from "@/constants/graph-layout";

/**
 * 수온·pH 추이 선 그래프.
 *
 * y축은 데이터를 따라 움직인다(`trendYScale`) — 0부터 그리면 수온 24~26 이 위쪽에
 * 눌러붙어 변화가 안 보인다. x축 라벨 형식은 화면이 정해서 내려준다(`toChartPoints`).
 */
export function TrendLineChart({
  points,
  unit,
  height,
  minStep,
  selectedIndex,
  onSelect,
}: {
  points: ChartPoint[];
  unit: string;
  height: number;
  /**
   * y축을 이보다 더 확대하지 않는다. 이 지표의 표기 해상도를 넣는다
   * (`displayResolution`) — 근거는 `trendYScale` 주석.
   */
  minStep: number;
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
  const viewportWidth = chartViewportWidth(width);
  const { plotHeight } = chartHeights(height);

  const scale = trendYScale(
    points.map((p) => p.value),
    minStep,
  );

  // 🔴 점 위 값 라벨도 축과 같은 자리수로 쓴다. 통계 바의 2자리를 여기까지 끌고 오면
  //    "25.63°C" 가 46dp 칸에서 줄바꿈돼 글자가 깨진 것처럼 보인다. 정확한 값은
  //    x축을 눌렀을 때 아래 값 바(`StatSummaryBar`)에서 자리수 그대로 보여준다.
  const text = (value: number) => `${value.toFixed(scale.digits)}${unit}`;

  const data = points.map((p, i) => ({
    value: p.value,
    label: p.label,
    hideDataPoint: !p.isAnchor && i !== selectedIndex,
    // 고른 칸은 점을 크게 띄운다 — 아래 라벨만 색이 바뀌면 그래프의 어느 지점인지 눈이 못 찾는다.
    dataPointColor: colors.chartLine,
    dataPointRadius: i === selectedIndex ? 5 : 3,
    dataPointText: p.isAnchor ? text(p.value) : undefined,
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
      noOfSections={Y_SECTIONS}
      yAxisOffset={scale.base}
      maxValue={scale.range}
      stepValue={scale.step}
      yAxisLabelTexts={yAxisTexts(scale)}
      yAxisTextStyle={{ color: colors.text, fontSize: 10 }}
      xAxisLabelTextStyle={{ color: colors.text, fontSize: 10 }}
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
       * 지금은 x축 라벨의 짧은 탭으로 고르고 값은 그래프 아래 값 바에 뜬다
       * (`StatSummaryBar`). 되살리지 마라 — 스크롤이 다시 막힌다.
       */
    />
  );
}
