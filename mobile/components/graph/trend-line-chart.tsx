import { useWindowDimensions } from "react-native";
import { LineChart } from "react-native-gifted-charts";

import { colors } from "@/constants/theme";
import { ChartPoint } from "@/constants/graph-mock";
import {
  CARD_PADDING,
  chartHeights,
  POINT_SPACING,
  SCREEN_PADDING,
  Y_AXIS_WIDTH,
} from "@/constants/graph-layout";

export function TrendLineChart({
  points,
  unit,
  height,
}: {
  points: ChartPoint[];
  unit: string;
  height: number;
}) {
  const { width } = useWindowDimensions();
  const viewportWidth = width - SCREEN_PADDING - CARD_PADDING - Y_AXIS_WIDTH;
  const { plotHeight } = chartHeights(height);

  const data = points.map((p) => ({
    value: p.value,
    label: p.label,
    hideDataPoint: !p.isAnchor,
    dataPointColor: colors.chartLine,
    dataPointRadius: 3,
    dataPointText: p.isAnchor ? `${p.value}${unit}` : undefined,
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
      noOfSections={4}
      yAxisTextStyle={{ color: colors.text, fontSize: 10 }}
      xAxisLabelTextStyle={{ color: colors.text, fontSize: 10 }}
      yAxisColor={colors.text}
      xAxisColor={colors.text}
      yAxisLabelSuffix={unit}
      scrollToEnd
      showScrollIndicator
      nestedScrollEnabled
    />
  );
}
