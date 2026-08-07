import { useWindowDimensions } from "react-native";
import { LineChart } from "react-native-gifted-charts";

import {
  LabelAnchor,
  XAxisLabelButton,
} from "@/components/graph/x-axis-label-button";
import { colors } from "@/constants/theme";
import { ChartPoint } from "@/constants/graph-metrics";
import {
  CHART_OVERFLOW_TOP,
  chartHeights,
  CHART_SECTIONS,
  chartViewportWidth,
  POINT_SPACING,
  trendYScale,
  Y_AXIS_WIDTH,
  yAxisTexts,
} from "@/constants/graph-layout";
import { useOlderPage } from "@/components/graph/use-older-page";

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
  digits,
  selectedIndex,
  onSelect,
  canLoadOlder,
  onLoadOlder,
}: {
  points: ChartPoint[];
  unit: string;
  height: number;
  /** 더 과거가 남아 있는가. 근거는 {@link useOlderPage} */
  canLoadOlder: boolean;
  /** 왼쪽 끝에 닿았다. 더 과거 한 페이지를 받아 앞에 붙인다 */
  onLoadOlder: () => void;
  /**
   * 점 위 값 라벨의 소수 자리수(`METRICS.digits`). 수온·pH 는 2다.
   *
   * ⚠️ **y축 눈금은 이걸 쓰지 않는다.** 눈금 자리수는 눈금 간격에서 나온다
   *    (`YScale.digits`) — 간격이 1인데 "24.00" 을 찍으면 축 칸을 넘겨 잘린다.
   *    같은 화면에 값은 2자리, 축은 정수로 뜨는 게 맞다.
   */
  digits: number;
  /**
   * 지금 고른 칸의 **인덱스**. 없으면 `null`.
   *
   * 🔴 라벨로 맞추지 않는다 — 일 단위에서는 같은 시각 문자열이 여러 날에 나올 수 있어
   *    엉뚱한 칸이 같이 선택된 것처럼 보인다.
   */
  selectedIndex: number | null;
  /** 고른 칸과 그 라벨의 화면 위치. 위치는 값 말풍선을 그 위에 띄우는 데 쓴다 */
  onSelect: (index: number, anchor: LabelAnchor | null) => void;
}) {
  const { width } = useWindowDimensions();
  const viewportWidth = chartViewportWidth(width);
  const { plotHeight } = chartHeights(height);

  const older = useOlderPage({
    count: points.length,
    canLoadOlder,
    onLoadOlder,
  });

  // y축을 표기 해상도보다 더 확대하지 않는다. 2자리로 쓰는 값이면 0.01 이 하한이다
  // — 근거는 `trendYScale` 의 `minStep` 주석.
  const scale = trendYScale(
    points.map((p) => p.value),
    Math.pow(10, -digits),
  );

  const text = (value: number) => `${value.toFixed(digits)}${unit}`;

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
        onPress={(anchor) => onSelect(i, anchor)}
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
      noOfSections={CHART_SECTIONS}
      yAxisOffset={scale.base}
      maxValue={scale.range}
      stepValue={scale.step}
      yAxisLabelTexts={yAxisTexts(scale)}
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
      // 🔴 `scrollToEnd` 는 과거를 받기 전까지만 참이다. 켜 두면 앞에 붙일 때마다
      //    콘텐츠 폭이 변해 현재로 튕겨 나간다(`useOlderPage` 주석).
      scrollRef={older.scrollRef}
      onScroll={older.handleScroll}
      scrollEventThrottle={16}
      scrollToEnd={older.scrollToEnd}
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
