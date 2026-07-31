import { useState } from "react";
import { LayoutChangeEvent, StyleSheet, View } from "react-native";
import { useSafeAreaInsets } from "react-native-safe-area-context";

import { ActivityBarChart } from "@/components/graph/activity-bar-chart";
import { AiSummaryCard, AI_SUMMARY_MAX_HEIGHT } from "@/components/graph/ai-summary-card";
import { AmmoniaChart } from "@/components/graph/ammonia-chart";
import { GraphTabs } from "@/components/graph/graph-tabs";
import { RangeToggle } from "@/components/graph/range-toggle";
import { StatSummaryBar, StatItem } from "@/components/graph/stat-summary-bar";
import { TrendLineChart } from "@/components/graph/trend-line-chart";
import { Header } from "@/components/header";
import { Text } from "@/components/text";
import { colors } from "@/constants/theme";
import {
  GRAPH_TABS,
  METRIC_SERIES,
  MetricId,
  NH3_SERIES,
  nh3ColorFor,
  RangeId,
} from "@/constants/graph-mock";

const CHART_CARD_VERTICAL_PADDING = 18;

export default function GraphScreen() {
  const insets = useSafeAreaInsets();
  const [metric, setMetric] = useState<MetricId>("temp");
  const [range, setRange] = useState<RangeId>("hour");
  const [chartCardHeight, setChartCardHeight] = useState(0);

  const title =
    metric === "nh3"
      ? range === "day"
        ? NH3_SERIES.dayTitle
        : NH3_SERIES.hourTitle
      : METRIC_SERIES[metric].title;
  const aiSummary = metric === "nh3" ? NH3_SERIES.aiSummary : METRIC_SERIES[metric].aiSummary;

  const statItems: StatItem[] =
    metric === "nh3"
      ? [
          {
            label: "현재 상태",
            value: NH3_SERIES.currentLevel,
            valueColor: nh3ColorFor(NH3_SERIES.currentLevel),
          },
          {
            label: "오늘 최고 단계",
            value: NH3_SERIES.worstLevel,
            valueColor: nh3ColorFor(NH3_SERIES.worstLevel),
          },
          { label: "정상 이탈 횟수", value: `${NH3_SERIES.alertCount}회` },
        ]
      : [
          { label: "최고", value: `${METRIC_SERIES[metric].max}${METRIC_SERIES[metric].unit}` },
          { label: "평균", value: `${METRIC_SERIES[metric].avg}${METRIC_SERIES[metric].unit}` },
          { label: "최저", value: `${METRIC_SERIES[metric].min}${METRIC_SERIES[metric].unit}` },
        ];

  const chartHeight = Math.max(chartCardHeight - CHART_CARD_VERTICAL_PADDING, 0);

  function handleChartCardLayout(e: LayoutChangeEvent) {
    setChartCardHeight(e.nativeEvent.layout.height);
  }

  return (
    <View style={[styles.screen, { paddingTop: insets.top + 16 }]}>
      <Header />

      <GraphTabs tabs={GRAPH_TABS} active={metric} onChange={setMetric} />

      <View style={styles.chartHeaderRow}>
        <Text style={styles.chartTitle} numberOfLines={1}>
          {title}
        </Text>
        <RangeToggle value={range} onChange={setRange} />
      </View>

      <View style={styles.chartCard} onLayout={handleChartCardLayout}>
        <View style={{ flex: 1, overflow: "hidden" }}>
          {chartHeight > 0 &&
            (metric === "activity" ? (
              <ActivityBarChart
                key={range}
                points={METRIC_SERIES.activity[range]}
                height={chartHeight}
              />
            ) : metric === "nh3" ? (
              <AmmoniaChart key={range} points={NH3_SERIES[range]} height={chartHeight} />
            ) : (
              <TrendLineChart
                key={range}
                points={METRIC_SERIES[metric][range]}
                unit={METRIC_SERIES[metric].unit}
                height={chartHeight}
              />
            ))}
        </View>
      </View>

      <StatSummaryBar items={statItems} />

      <View style={{ height: AI_SUMMARY_MAX_HEIGHT }}>
        <AiSummaryCard text={aiSummary} />
      </View>
    </View>
  );
}

const styles = StyleSheet.create({
  screen: {
    flex: 1,
    backgroundColor: colors.bg,
    paddingHorizontal: 16,
    paddingBottom: 12,
  },

  chartHeaderRow: {
    flexDirection: "row",
    justifyContent: "space-between",
    alignItems: "center",
    marginBottom: 12,
  },

  chartTitle: {
    fontSize: 15,
    fontFamily: "Pretendard-SemiBold",
    color: colors.text,
  },

  chartCard: {
    flex: 1,
    backgroundColor: colors.bg,
    borderRadius: 16,
    borderWidth: 1,
    borderColor: colors.border,
    padding: 14,
    paddingBottom: 4,
  },
});
