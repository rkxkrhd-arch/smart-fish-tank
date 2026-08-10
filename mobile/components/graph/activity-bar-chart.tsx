import { useWindowDimensions, View } from "react-native";
import { BarChart } from "react-native-gifted-charts";

import {
  LabelAnchor,
  XAxisLabelButton,
} from "@/components/graph/x-axis-label-button";
import { Text } from "@/components/text";
import { colors } from "@/constants/theme";
import { ChartPoint } from "@/constants/graph-metrics";
import {
  BAR_WIDTH,
  barYScale,
  CHART_OVERFLOW_TOP,
  chartHeights,
  CHART_SECTIONS,
  chartViewportWidth,
  POINT_SPACING,
  Y_AXIS_WIDTH,
  yAxisTexts,
} from "@/constants/graph-layout";
import { useOlderPage } from "@/components/graph/use-older-page";

/**
 * 활동량 막대 그래프.
 *
 * ## y축은 0에서 시작하고, 상한만 데이터를 따라간다
 *
 * 🔴 예전에는 상한이 **100 으로 고정**이었다. `activity_level` 의 의도된 범위는 0~100 이지만
 *    변환 기준이 아직 미정이고(`AiVisionPayload.activityLevel` — "실제 어항 영상을 수집한 후
 *    조정") DB 의 옛 행은 0~9 였다. 즉 100 은 확정된 사실이 아니라 목표였고, 그동안
 *    **값이 작으면 막대가 바닥에 붙어 안 보였고 100을 넘으면 잘려 나갔다.**
 *
 *    지금은 `barYScale` 이 상한을 잡는다. 바닥은 계속 0 이다 — 막대는 길이로 크기를
 *    말하므로 아래를 잘라내면 20과 40이 열 배 차이로 보인다.
 */
export function ActivityBarChart({
  points,
  height,
  selectedIndex,
  onSelect,
  canLoadOlder,
  onLoadOlder,
}: {
  points: ChartPoint[];
  height: number;
  /** 더 과거가 남아 있는가. 근거는 {@link useOlderPage} */
  canLoadOlder: boolean;
  /** 왼쪽 끝에 닿았다. 더 과거 한 페이지를 받아 앞에 붙인다 */
  onLoadOlder: () => void;
  /** 지금 고른 칸의 인덱스. 근거는 {@link TrendLineChart} 의 같은 prop 과 같다. */
  selectedIndex: number | null;
  /** 고른 칸과 그 라벨의 화면 위치. 근거는 {@link TrendLineChart} 의 같은 prop 과 같다 */
  onSelect: (index: number, anchor: LabelAnchor | null) => void;
}) {
  const { width } = useWindowDimensions();
  const viewportWidth = chartViewportWidth(width);
  const barSpacing = POINT_SPACING - BAR_WIDTH;
  const { plotHeight } = chartHeights(height);

  const older = useOlderPage({
    count: points.length,
    canLoadOlder,
    onLoadOlder,
  });

  // 값이 0행이 아니라 **전부 0** 인 경우(카메라는 붙었는데 움직임이 없는 밤)에는
  // 의도한 전체 범위 0~100 을 세운다. 축이 0~4 로 좁아지면 없는 정밀도가 보인다.
  const scale = barYScale(points.map((p) => p.value));

  const data = points.map((p, i) => ({
    value: p.value,
    label: p.label,
    // 고른 막대만 진하게. 색을 바꾸지 않고 투명도만 내려 다른 지표와 색이 어긋나지 않게 한다.
    frontColor: colors.chartLine,
    opacity: selectedIndex === null || i === selectedIndex ? 1 : 0.45,
    // 🔴 **정수로 반올림해서 보여준다.** `value` 는 서버가 준 그 칸의 평균이라
    //    `20.333333333` 처럼 온다(`toChartPoints` 의 `Number(p.avg)`). 그대로 찍으면
    //    좁은 라벨 상자 안에서 줄바꿈돼 글자가 깨진 것처럼 보였다.
    //
    //    막대 높이(`value`)는 원값 그대로 둔다 — 표시만 줄이고 그림은 정확하게 그린다.
    //    활동량은 `vision_result.activity_level` 이 INT 라 애초에 소수점이 없는 값이고,
    //    "20.3%" 를 띄우면 0.1 단위로 재는 값처럼 보인다(통계 바도 같은 이유로 0자리다).
    topLabelComponent: p.isAnchor
      ? () => (
          // 상자를 한 칸 폭으로 잡는다. 라벨은 눈금 칸에만 붙어(`isAnchor`) 서로 떨어져
          // 있으므로 칸 폭까지 넓혀도 옆 라벨과 겹치지 않는다.
          <View style={{ width: POINT_SPACING, alignItems: "center" }}>
            <Text
              numberOfLines={1}
              style={{
                fontSize: 10,
                fontFamily: "Pretendard-SemiBold",
                color: colors.text,
              }}
            >
              {Math.round(p.value)}%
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
        onPress={(anchor) => onSelect(i, anchor)}
      />
    ),
  }));

  return (
    <BarChart
      data={data}
      width={viewportWidth}
      yAxisLabelWidth={Y_AXIS_WIDTH}
      height={plotHeight}
      overflowTop={CHART_OVERFLOW_TOP}
      barWidth={BAR_WIDTH}
      spacing={barSpacing}
      initialSpacing={12}
      endSpacing={20}
      barBorderRadius={3}
      noOfSections={CHART_SECTIONS}
      maxValue={scale.range}
      stepValue={scale.step}
      yAxisLabelTexts={yAxisTexts(scale)}
      yAxisLabelSuffix="%"
      rulesType="solid"
      rulesColor={colors.border}
      yAxisTextStyle={{
        color: colors.text,
        fontSize: 10,
        fontFamily: "Pretendard-Bold",
      }}
      /* x축 글자의 정본은 `labelComponent` 다. 근거는 {@link TrendLineChart} 의 같은 자리. */
      xAxisLabelTextStyle={{
        color: colors.text,
        fontSize: 10,
        fontFamily: "Pretendard-Bold",
      }}
      yAxisColor={colors.text}
      xAxisColor={colors.text}
      // 🔴 근거는 {@link TrendLineChart} 의 같은 자리 — 앞에 붙일 때마다 현재로 튕긴다.
      scrollRef={older.scrollRef}
      onScroll={older.handleScroll}
      scrollEventThrottle={16}
      scrollToEnd={older.scrollToEnd}
      showScrollIndicator
      nestedScrollEnabled
      /* 🔴 `pointerConfig` 를 쓰지 않는다. 근거는 {@link TrendLineChart} 의 같은 자리. */
    />
  );
}
