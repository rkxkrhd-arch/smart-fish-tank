import { useWindowDimensions, View } from "react-native";
import { BarChart } from "react-native-gifted-charts";

import { XAxisLabelButton } from "@/components/graph/x-axis-label-button";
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
  selectedIndex,
  onSelect,
}: {
  points: ChartPoint[];
  height: number;
  /** 지금 고른 칸의 인덱스. 근거는 {@link TrendLineChart} 의 같은 prop 과 같다. */
  selectedIndex: number | null;
  onSelect: (index: number, point: ChartPoint) => void;
}) {
  const { width } = useWindowDimensions();
  const viewportWidth = width - SCREEN_PADDING - CARD_PADDING - Y_AXIS_WIDTH;
  const barSpacing = POINT_SPACING - BAR_WIDTH;
  const { plotHeight } = chartHeights(height);

  const data = points.map((p, i) => ({
    value: p.value,
    label: p.label,
    // 고른 막대만 진하게. 색을 바꾸지 않고 투명도만 내려 다른 지표와 색이 어긋나지 않게 한다.
    frontColor: colors.chartLine,
    opacity: selectedIndex === null || i === selectedIndex ? 1 : 0.45,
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
    // 🔴 x축 라벨을 눌러서 고른다. 근거는 `XAxisLabelButton` 주석.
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
      /* 🔴 `pointerConfig` 를 쓰지 않는다. 근거는 {@link TrendLineChart} 의 같은 자리. */
    />
  );
}
