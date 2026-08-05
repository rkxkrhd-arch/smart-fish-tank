import { useFocusEffect } from "expo-router";
import { useCallback, useEffect, useMemo, useState } from "react";
import { LayoutChangeEvent, StyleSheet, View } from "react-native";
import { useSafeAreaInsets } from "react-native-safe-area-context";

import { ActivityBarChart } from "@/components/graph/activity-bar-chart";
import { AiSummaryCard, AI_SUMMARY_MAX_HEIGHT } from "@/components/graph/ai-summary-card";
import { AmmoniaChart } from "@/components/graph/ammonia-chart";
import { GraphTabs } from "@/components/graph/graph-tabs";
import { RangeToggle } from "@/components/graph/range-toggle";
import { RefreshRow } from "@/components/graph/refresh-row";
import { StatSummaryBar, StatItem } from "@/components/graph/stat-summary-bar";
import { TrendLineChart } from "@/components/graph/trend-line-chart";
import { Header } from "@/components/header";
import { Text } from "@/components/text";
import { colors } from "@/constants/theme";
import {
  ammoniaLevelLabel,
  formatStat,
  toAmmoniaPoints,
  toChartPoints,
} from "@/constants/graph-adapter";
import {
  GRAPH_TABS,
  METRIC_SERIES,
  MetricId,
  NH3_SERIES,
  nh3ColorFor,
  RangeId,
} from "@/constants/graph-mock";
import { GraphInterval, GraphMetric } from "@/lib/api/graph";
import { useGraphStore } from "@/store/graph-store";

const CHART_CARD_VERTICAL_PADDING = 18;

/** 화면 탭 id → 서버 계약값. 활동량은 아직 목업이라 뺀다. */
const SERVER_METRIC: Partial<Record<MetricId, GraphMetric>> = {
  temp: "TEMPERATURE",
  ph: "PH",
  nh3: "AMMONIA",
};

const SERVER_INTERVAL: Record<RangeId, GraphInterval> = {
  hour: "HOUR",
  day: "DAY",
};

/** 지표별 소수 자리수. 수온 24.4923 을 그대로 띄우면 읽기 어렵다. */
const STAT_DIGITS: Record<string, number> = { temp: 2, ph: 2 };

export default function GraphScreen() {
  const insets = useSafeAreaInsets();
  const [metric, setMetric] = useState<MetricId>("temp");
  const [range, setRange] = useState<RangeId>("hour");
  const [chartCardHeight, setChartCardHeight] = useState(0);

  const {
    historyOf,
    summaryOf,
    aiSummaryOf,
    updatedAt,
    loading,
    loaded,
    refresh,
    ensureAiSummary,
    refreshAiSummary,
  } = useGraphStore();

  // 처음 들어올 때만 자동으로 받는다. 이후 탭·구간 전환은 캐시를 쓰고,
  // 갱신은 새로고침 버튼으로 한다.
  useFocusEffect(
    useCallback(() => {
      if (!loaded && !loading) refresh();
    }, [loaded, loading, refresh]),
  );

  const serverMetric = SERVER_METRIC[metric];
  const serverInterval = SERVER_INTERVAL[range];

  // AI 요약만 지연 로딩이다. 그 지표를 실제로 볼 때 하나만 받는다.
  //
  // 🔴 refresh() 에 묶지 않는 이유 — 그쪽은 여러 건을 await 한 뒤 한 번에 그리므로,
  //    AI 를 끼우면 모델이 답할 때까지 그래프가 통째로 안 뜬다(2~5초씩).
  //
  // 🔴 의존성에 serverInterval 이 없다. 요약은 지표당 하나이고 시간/일 토글은
  //    같은 문장을 공유한다(2026-08-04 결정). 넣으면 토글할 때마다 모델 호출이
  //    새로 나가고, 같은 지표인데 문장이 계속 바뀌어 값이 변한 것처럼 읽힌다.
  useEffect(() => {
    if (serverMetric) ensureAiSummary(serverMetric);
  }, [serverMetric, ensureAiSummary]);

  // 새로고침은 그래프와 요약을 같이 갱신한다. 서버에 캐시가 없어 요약도 새로 만들어진다.
  const handleRefresh = useCallback(() => {
    refresh();
    if (serverMetric) refreshAiSummary(serverMetric);
  }, [refresh, refreshAiSummary, serverMetric]);

  const history = serverMetric
    ? historyOf(serverMetric, serverInterval)
    : undefined;
  const summary = serverMetric ? summaryOf(serverMetric) : undefined;

  const chartPoints = useMemo(
    () => toChartPoints(history, serverInterval),
    [history, serverInterval],
  );

  const ammoniaPoints = useMemo(
    () => toAmmoniaPoints(history, serverInterval),
    [history, serverInterval],
  );

  const title =
    metric === "nh3"
      ? range === "day"
        ? NH3_SERIES.dayTitle
        : NH3_SERIES.hourTitle
      : METRIC_SERIES[metric].title;

  // 서버 지표가 배선된 탭(수온·pH·암모니아)은 실제 AI 요약을 쓴다.
  //
  // 활동량만 목업을 유지한다 — 차트 자체가 아직 목업이라(SERVER_METRIC 에 없다)
  // 요약만 진짜로 만들면 글과 그림이 서로 다른 데이터를 말하게 된다.
  // SERVER_METRIC 에 없는 탭은 활동량 하나뿐이라 리터럴로 집는다
  // (METRIC_SERIES 는 nh3 키가 없는 타입이라 metric 으로 인덱싱할 수 없다).
  const aiSummary = serverMetric
    ? aiSummaryOf(serverMetric)
    : METRIC_SERIES.activity.aiSummary;

  // 통계 바는 항상 지난 24시간이다. 시간↔일 을 바꿔도 값이 안 바뀐다(서버 계약).
  const statItems: StatItem[] = useMemo(() => {
    if (metric === "activity") {
      return [
        { label: "최고", value: `${METRIC_SERIES.activity.max}` },
        { label: "평균", value: `${METRIC_SERIES.activity.avg}` },
        { label: "최저", value: `${METRIC_SERIES.activity.min}` },
      ];
    }

    if (metric === "nh3") {
      const worst = ammoniaLevelLabel(summary?.worstLevel ?? null);
      return [
        {
          label: "24시간 최고 단계",
          value: worst,
          valueColor: worst === "—" ? undefined : nh3ColorFor(worst),
        },
        {
          // 🔴 null 을 0 으로 바꾸지 않는다. 서버는 "측정을 못 했다" 를 null 로,
          //    "측정했는데 한 번도 안 벗어났다" 를 0 으로 구분해서 준다
          //    (`countAmmoniaRisingEdges`). `?? 0` 으로 접으면 **센서가 죽은 어항에
          //    "정상 이탈 0회" 가 떠서 안전하다고 읽힌다** — 정확히 반대다.
          label: "정상 이탈 횟수",
          value:
            summary?.abnormalCount === null ||
            summary?.abnormalCount === undefined
              ? "—"
              : `${summary.abnormalCount}회`,
        },
      ];
    }

    const digits = STAT_DIGITS[metric] ?? 1;
    const unit = metric === "temp" ? "°C" : "";
    return [
      { label: "최고", value: `${formatStat(summary?.max ?? null, digits)}${unit}` },
      { label: "평균", value: `${formatStat(summary?.avg ?? null, digits)}${unit}` },
      { label: "최저", value: `${formatStat(summary?.min ?? null, digits)}${unit}` },
    ];
  }, [metric, summary]);

  const chartHeight = Math.max(chartCardHeight - CHART_CARD_VERTICAL_PADDING, 0);

  function handleChartCardLayout(e: LayoutChangeEvent) {
    setChartCardHeight(e.nativeEvent.layout.height);
  }

  const hasData =
    metric === "activity" ||
    (metric === "nh3" ? ammoniaPoints : chartPoints).length > 0;

  return (
    <View style={[styles.screen, { paddingTop: insets.top + 16 }]}>
      <Header />

      <GraphTabs tabs={GRAPH_TABS} active={metric} onChange={setMetric} />

      <View style={styles.chartHeaderRow}>
        <Text style={styles.chartTitle} numberOfLines={1}>
          {title}
        </Text>
        <RefreshRow updatedAt={updatedAt} loading={loading} onRefresh={handleRefresh} />
        <View style={{ flex: 1 }} />
        <RangeToggle value={range} onChange={setRange} />
      </View>

      <View style={styles.chartCard} onLayout={handleChartCardLayout}>
        <View style={{ flex: 1, overflow: "hidden" }}>
          {chartHeight > 0 &&
            (!hasData ? (
              <View style={styles.emptyBox}>
                <Text style={styles.empty}>
                  {loading ? "불러오는 중이에요" : "표시할 데이터가 없어요"}
                </Text>
              </View>
            ) : metric === "activity" ? (
              <ActivityBarChart
                key={range}
                points={METRIC_SERIES.activity[range]}
                height={chartHeight}
              />
            ) : metric === "nh3" ? (
              <AmmoniaChart key={range} points={ammoniaPoints} height={chartHeight} />
            ) : (
              <TrendLineChart
                key={`${metric}-${range}`}
                points={chartPoints}
                unit={METRIC_SERIES[metric].unit}
                digits={STAT_DIGITS[metric] ?? 1}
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
    alignItems: "center",
    gap: 8,
    marginBottom: 8,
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

  emptyBox: {
    flex: 1,
    alignItems: "center",
    justifyContent: "center",
  },

  empty: {
    fontSize: 12,
    fontFamily: "Pretendard-Medium",
    color: colors.textMuted,
  },
});
