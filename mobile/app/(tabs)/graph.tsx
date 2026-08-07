import { useFocusEffect } from "expo-router";
import { useCallback, useEffect, useMemo, useState } from "react";
import { LayoutChangeEvent, StyleSheet, View } from "react-native";
import { useSafeAreaInsets } from "react-native-safe-area-context";

import { ActivityBarChart } from "@/components/graph/activity-bar-chart";
import { AiSummaryCard, AI_SUMMARY_MAX_HEIGHT } from "@/components/graph/ai-summary-card";
import { AmmoniaChart } from "@/components/graph/ammonia-chart";
import { GraphTabs } from "@/components/graph/graph-tabs";
import { PointDetail, PointDetailBar } from "@/components/graph/point-detail-bar";
import { CHART_OVERFLOW_TOP } from "@/constants/graph-layout";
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

/** `chartCard` 의 위아래 패딩 합. 스타일을 고치면 여기도 같이 고쳐야 한다. */
const CHART_CARD_VERTICAL_PADDING = 8;

/**
 * 화면 탭 id → 서버 계약값.
 *
 * 🔴 활동량을 여기에 넣었다 (S15P11E205-273). 그전에는 목업이었다 — 차트·통계·AI 요약이
 * 전부 하드코딩된 숫자와 문장이었다.
 *
 * `vision_result` 는 아직 0행이지만 **그래서 배선을 미루면 안 된다.** 서버는 표본이 0건일 때
 * "카메라 모듈이 연결되면 표시됩니다" 를 내려주도록 이미 되어 있고(`NoDataMessages`),
 * 목업을 남겨 두면 데이터가 들어와도 **화면이 영원히 가짜 숫자를 보여준다** — 그리고
 * 글과 그림이 멀쩡히 있어서 아무도 눈치채지 못한다.
 */
const SERVER_METRIC: Record<MetricId, GraphMetric> = {
  temp: "TEMPERATURE",
  ph: "PH",
  nh3: "AMMONIA",
  activity: "ACTIVITY",
};

const SERVER_INTERVAL: Record<RangeId, GraphInterval> = {
  hour: "HOUR",
  day: "DAY",
};

/**
 * 지표별 소수 자리수. 수온 24.4923 을 그대로 띄우면 읽기 어렵다.
 *
 * 활동량은 **0** 이다 — `vision_result.activity_level` 이 INT 라 소수점이 없다.
 * "54.0%" 를 띄우면 0.1 단위로 측정되는 값처럼 보인다.
 */
const STAT_DIGITS: Record<string, number> = { temp: 2, ph: 2, activity: 0 };

/**
 * 통계 바 값에 붙일 단위.
 *
 * ⚠️ 활동량의 `%` 는 **아직 확정된 척도가 아니다.** 의도된 범위는 0~100 이지만 변환 기준이
 * 미정이고(`AiVisionPayload.activityLevel`) DB 의 옛 행은 0~9 였다. AI 파트가 0~100 을
 * 확정하면 그대로 맞고, 그 전에 값이 들어오면 "9%" 처럼 실제보다 낮게 읽힐 수 있다.
 */
const STAT_UNIT: Record<string, string> = { temp: "°C", activity: "%" };

export default function GraphScreen() {
  const insets = useSafeAreaInsets();
  const [metric, setMetric] = useState<MetricId>("temp");
  const [range, setRange] = useState<RangeId>("hour");
  const [chartCardHeight, setChartCardHeight] = useState(0);

  /**
   * x축에서 고른 칸의 인덱스. 없으면 `null`.
   *
   * 🔴 점 자체가 아니라 **인덱스만** 들고 있다. 새로고침으로 배열이 갈리면 들고 있던 점은
   *    화면에 없는 옛 값이 되는데, 인덱스면 지금 배열에서 다시 꺼내므로 그럴 일이 없다.
   *
   * 🔴 지표·구간이 바뀌면 **반드시 지운다**(아래 useEffect). 안 지우면 수온에서 고른 인덱스가
   *    pH 차트에 그대로 남아, 누른 적 없는 칸이 선택된 채로 다른 지표의 값을 보여준다.
   */
  const [selectedIndex, setSelectedIndex] = useState<number | null>(null);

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

  // 탭·구간을 옮기면 고른 칸을 버린다. 같은 인덱스라도 다른 시각·다른 지표의 값이다.
  useEffect(() => {
    setSelectedIndex(null);
  }, [metric, range]);

  // AI 요약만 지연 로딩이다. 그 지표를 실제로 볼 때 하나만 받는다.
  //
  // 🔴 refresh() 에 묶지 않는 이유 — 그쪽은 여러 건을 await 한 뒤 한 번에 그리므로,
  //    AI 를 끼우면 모델이 답할 때까지 그래프가 통째로 안 뜬다(2~5초씩).
  //
  // 🔴 의존성에 serverInterval 이 없다. 요약은 지표당 하나이고 시간/일 토글은
  //    같은 문장을 공유한다(2026-08-04 결정). 넣으면 토글할 때마다 모델 호출이
  //    새로 나가고, 같은 지표인데 문장이 계속 바뀌어 값이 변한 것처럼 읽힌다.
  useEffect(() => {
    ensureAiSummary(serverMetric);
  }, [serverMetric, ensureAiSummary]);

  // 새로고침은 그래프와 요약을 같이 갱신한다. 서버에 캐시가 없어 요약도 새로 만들어진다.
  const handleRefresh = useCallback(() => {
    refresh();
    refreshAiSummary(serverMetric);
  }, [refresh, refreshAiSummary, serverMetric]);

  const history = historyOf(serverMetric, serverInterval);
  const summary = summaryOf(serverMetric);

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

  // 네 탭 모두 실제 AI 요약을 쓴다. 표본이 0건인 지표는 서버가 지표에 맞는 안내 문구를
  // 내려준다("카메라 모듈이 연결되면 표시됩니다").
  const aiSummary = aiSummaryOf(serverMetric);

  // 통계 바는 항상 지난 24시간이다. 시간↔일 을 바꿔도 값이 안 바뀐다(서버 계약).
  const statItems: StatItem[] = useMemo(() => {
    if (metric === "nh3") {
      const worst = ammoniaLevelLabel(summary?.worstLevel ?? null);
      return [
        {
          // 기간은 통계 바가 "최근 24시간" 으로 한 번 말한다. 여기서 또 적으면 겹친다.
          label: "최고 단계",
          value: worst,
          valueColor: worst === "—" ? undefined : nh3ColorFor(worst),
        },
        {
          // 🔴 null 을 0 으로 바꾸지 않는다 (S15P11E205-273). 서버는 "측정을 못 했다" 를
          //    null 로, "측정했는데 한 번도 안 벗어났다" 를 0 으로 구분해서 준다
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
    const unit = STAT_UNIT[metric] ?? "";

    // 값이 없으면 단위를 붙이지 않는다 — "—°C" 는 0도로 읽히거나 그냥 깨져 보인다.
    const stat = (value: number | null | undefined) => {
      const text = formatStat(value ?? null, digits);
      return value === null || value === undefined ? text : `${text}${unit}`;
    };

    return [
      { label: "최고", value: stat(summary?.max) },
      { label: "평균", value: stat(summary?.avg) },
      { label: "최저", value: stat(summary?.min) },
    ];
  }, [metric, summary]);

  // 🔴 값 줄({@link PointDetailBar})의 높이를 빼지 않는다 — 그 줄은 차트 **위에 겹쳐**
  //    뜨기 때문에 레이아웃 높이를 쓰지 않는다. 예전에는 자리를 미리 잡아 뒀는데,
  //    안내 문구를 없애고 나니 아무것도 없는 26dp 가 제목과 그래프 사이를 벌려 놨다.
  const chartHeight = Math.max(
    chartCardHeight - CHART_CARD_VERTICAL_PADDING - CHART_OVERFLOW_TOP,
    0,
  );

  const handleSelect = useCallback((index: number) => {
    setSelectedIndex(index);
  }, []);

  // 고른 인덱스를 **지금 배열에서** 다시 꺼낸다. 새로고침으로 점이 줄면 인덱스가 범위를
  // 벗어날 수 있어 `?? null` 로 받는다 — 그때는 값 줄이 안내 문구로 돌아간다.
  const detail: PointDetail | null = useMemo(() => {
    if (selectedIndex === null) return null;

    if (metric === "nh3") {
      const p = ammoniaPoints[selectedIndex];
      return p ? { kind: "level", at: p.at, level: p.level } : null;
    }

    const p = chartPoints[selectedIndex];
    return p ? { kind: "range", point: p } : null;
  }, [selectedIndex, metric, chartPoints, ammoniaPoints]);

  function handleChartCardLayout(e: LayoutChangeEvent) {
    setChartCardHeight(e.nativeEvent.layout.height);
  }

  // 🔴 활동량도 예외가 아니다 (S15P11E205-273). 예전에는 `metric === "activity" ||` 가
  //    앞에 붙어 있어서 목업 차트가 언제나 그려졌다. 실 데이터를 붙인 지금 그 예외를
  //    남겨 두면 데이터가 0행인데 빈 차트 틀이 그려진다.
  const hasData = (metric === "nh3" ? ammoniaPoints : chartPoints).length > 0;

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
        {/* 차트 **위쪽에 겹쳐** 띄운다. 아래에 두면 x축 라벨을 누르는 손가락에 가리고,
            흐름에 넣으면 아무것도 안 골랐을 때 빈 줄이 제목과 그래프를 벌려 놓는다.
            겹치는 자리는 y축 최댓값 위 여백이라 선·막대와 부딪히지 않는다. */}
        <View style={styles.detailOverlay} pointerEvents="none">
          <PointDetailBar
            detail={detail}
            unit={STAT_UNIT[metric] ?? ""}
            digits={STAT_DIGITS[metric] ?? 1}
          />
        </View>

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
                points={chartPoints}
                height={chartHeight}
                selectedIndex={selectedIndex}
                onSelect={handleSelect}
              />
            ) : metric === "nh3" ? (
              <AmmoniaChart
                key={range}
                points={ammoniaPoints}
                height={chartHeight}
                selectedIndex={selectedIndex}
                onSelect={handleSelect}
              />
            ) : (
              <TrendLineChart
                key={`${metric}-${range}`}
                points={chartPoints}
                unit={METRIC_SERIES[metric].unit}
                digits={STAT_DIGITS[metric] ?? 1}
                height={chartHeight}
                selectedIndex={selectedIndex}
                onSelect={handleSelect}
              />
            ))}
        </View>
      </View>

      <StatSummaryBar items={statItems} />

      {/* 높이는 여기서 고정한다(차트가 요약 도착에 밀리지 않게). 넘치는 글은
          카드 안에서 스크롤된다 — 이 화면 자체는 스크롤되지 않는다. */}
      <View style={{ height: AI_SUMMARY_MAX_HEIGHT }}>
        <AiSummaryCard text={aiSummary} scrollable />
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
    fontFamily: "Pretendard-Bold",
    color: colors.text,
  },

  // 테두리를 두지 않는다. 안에 이미 축과 눈금선이라는 선이 많아서, 바깥 테두리까지 있으면
  // 선이 겹겹이 쌓여 그래프가 답답해진다. 카드는 여백으로만 구분한다.
  chartCard: {
    flex: 1,
    backgroundColor: colors.bg,
    borderRadius: 16,
    paddingTop: 4,
    // ⚠️ 좌우 값을 바꾸면 graph-layout 의 CARD_PADDING 도 같이 고쳐야 한다 —
    //    차트가 그 상수로 자기 폭을 계산한다(합이 안 맞으면 오른쪽이 뜬다).
    paddingHorizontal: 6,
    paddingBottom: 4,
  },

  // 값 줄이 차트 위에 얹히는 자리. 배경을 깔아 뒤의 눈금선이 글자에 겹쳐 보이지 않게 한다.
  detailOverlay: {
    position: "absolute",
    top: 4,
    left: 6,
    right: 6,
    zIndex: 2,
    backgroundColor: colors.bg,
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
