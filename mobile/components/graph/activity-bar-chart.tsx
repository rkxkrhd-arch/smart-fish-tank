import { useWindowDimensions, View } from "react-native";
import { BarChart } from "react-native-gifted-charts";

import { PointTooltip, TOOLTIP_WIDTH } from "@/components/graph/point-tooltip";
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

/**
 * 활동량 막대 그래프.
 *
 * ## 🔴 y축 상한이 100 으로 고정이다 — 척도가 확정되면 다시 봐야 한다
 *
 * `activity_level` 의 의도된 범위는 0~100 이지만 **변환 기준이 아직 미정**이다
 * (`AiVisionPayload.activityLevel` javadoc — "실제 어항 영상을 수집한 후 조정").
 * DB 의 옛 행은 0~9 였다. 즉 상한 100 은 확정된 사실이 아니라 목표다.
 *
 * 그래서 값이 100 을 넘으면 막대가 잘린다. 지금 데이터가 0행이라 실害가 없지만,
 * Jetson 이 값을 보내기 시작하면 **실제 분포를 먼저 확인해야 한다.**
 */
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
    // 툴팁이 최고·최저를 꺼내 쓸 원본. 근거는 TrendLineChart 의 같은 줄과 같다.
    point: p,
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
      scrollToEnd
      showScrollIndicator
      nestedScrollEnabled
      /** 짚으면 그 칸의 최고·평균·최저. 규칙은 {@link TrendLineChart} 와 같다. */
      pointerConfig={{
        pointerStripHeight: plotHeight,
        pointerStripColor: colors.border,
        pointerStripWidth: 1,
        pointerColor: colors.chartLine,
        radius: 4,
        pointerLabelWidth: TOOLTIP_WIDTH,
        pointerLabelHeight: 62,
        shiftPointerLabelY: -8,
        autoAdjustPointerLabelPosition: true,
        persistPointer: false,
        pointerLabelComponent: (items: { point?: ChartPoint }[]) => {
          const point = items?.[0]?.point;
          if (!point) return null;
          // 활동량은 정수다. 소수를 붙이면 0.01 단위로 측정되는 값처럼 보인다.
          return <PointTooltip point={point} unit="%" digits={0} />;
        },
      }}
    />
  );
}
