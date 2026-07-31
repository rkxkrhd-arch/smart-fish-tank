import { useWindowDimensions, View } from "react-native";
import { BarChart } from "react-native-gifted-charts";

import { Text } from "@/components/text";
import { colors } from "@/constants/theme";
import { ChartPoint } from "@/constants/graph-mock";
import {
  BAR_WIDTH,
  CARD_PADDING,
  chartHeights,
  POINT_SPACING,
  SCREEN_PADDING,
  Y_AXIS_WIDTH,
} from "@/constants/graph-layout";

export function ActivityBarChart({
  points,
  height,
}: {
  points: ChartPoint[];
  height: number;
}) {
  const { width } = useWindowDimensions();
  const viewportWidth = width - SCREEN_PADDING - CARD_PADDING - Y_AXIS_WIDTH;
  const barSpacing = POINT_SPACING - BAR_WIDTH;
  const { plotHeight } = chartHeights(height);

  const data = points.map((p) => ({
    value: p.value,
    label: p.label,
    frontColor: colors.chartLine,
    topLabelComponent: p.isAnchor
      ? () => (
          <View style={{ width: BAR_WIDTH + 20, alignItems: "center" }}>
            <Text
              style={{
                fontSize: 10,
                fontFamily: "Pretendard-SemiBold",
                color: colors.text,
              }}
            >
              {p.value}%
            </Text>
          </View>
        )
      : undefined,
    topLabelComponentHeight: p.isAnchor ? 18 : 0,
    labelTextStyle: p.isAnchor
      ? { color: colors.text, fontSize: 10, fontFamily: "Pretendard-SemiBold" }
      : undefined,
  }));

  return (
    <BarChart
      data={data}
      width={viewportWidth}
      yAxisLabelWidth={Y_AXIS_WIDTH}
      height={plotHeight}
      overflowTop={26}
      barWidth={BAR_WIDTH}
      spacing={barSpacing}
      initialSpacing={12}
      endSpacing={20}
      barBorderRadius={3}
      maxValue={100}
      noOfSections={4}
      yAxisLabelSuffix="%"
      rulesType="solid"
      rulesColor={colors.border}
      yAxisTextStyle={{ color: colors.text, fontSize: 10 }}
      xAxisLabelTextStyle={{ color: colors.text, fontSize: 10 }}
      yAxisColor={colors.text}
      xAxisColor={colors.text}
      isAnimated
      scrollToEnd
      showScrollIndicator
      nestedScrollEnabled
    />
  );
}
