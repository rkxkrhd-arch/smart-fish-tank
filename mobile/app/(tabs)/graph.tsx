import { useFocusEffect } from "expo-router";
import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { LayoutChangeEvent, StyleSheet, View } from "react-native";
import { useSafeAreaInsets } from "react-native-safe-area-context";

import { ActivityBarChart } from "@/components/graph/activity-bar-chart";
import { AiSummaryCard, AI_SUMMARY_MAX_HEIGHT } from "@/components/graph/ai-summary-card";
import { AmmoniaChart } from "@/components/graph/ammonia-chart";
import { GraphTabs } from "@/components/graph/graph-tabs";
import { PointPopover } from "@/components/graph/point-popover";
import { RangeToggle } from "@/components/graph/range-toggle";
import { RefreshRow } from "@/components/graph/refresh-row";
import { StatSummaryBar, StatItem } from "@/components/graph/stat-summary-bar";
import { TrendLineChart } from "@/components/graph/trend-line-chart";
import { LabelAnchor } from "@/components/graph/x-axis-label-button";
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
  METRICS,
  MetricId,
  nh3ColorFor,
  RangeId,
} from "@/constants/graph-metrics";
import { GraphInterval, GraphMetric } from "@/lib/api/graph";
import { useGraphStore } from "@/store/graph-store";

/**
 * 차트 카드가 그래프 말고 쓰는 세로 높이(위·아래 패딩 합).
 *
 * 🔴 아래 `chartCard` 스타일과 반드시 같아야 한다. 실제보다 작게 잡으면 차트가 카드를
 *    넘겨 **x축 라벨이 잘리는데, 그 라벨이 곧 값을 고르는 자리다.** 크게 잡으면 카드
 *    아래에 빈 띠가 남아 24시간 값 바와 사이가 벌어진다.
 *
 * 🔴 여기서 `CHART_OVERFLOW_TOP` 을 또 빼면 안 된다. 그 여백은 이미 `X_AXIS_HEIGHT`
 *    안에 들어 있어서(`graph-layout.ts`), 두 번 빼면 차트가 그만큼 짧아지고 그래프
 *    아래에 빈 띠가 남는다.
 */
const CARD_PADDING_TOP = 4;
const CARD_PADDING_BOTTOM = 4;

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

  /**
   * 말풍선을 띄울 자리. **이 화면 기준**이고 x 는 눌린 라벨의 가운데, y 는 그 위쪽 끝이다.
   *
   * 🔴 `selectedIndex` 와 따로 둔다. 인덱스는 그래프 위 강조 표시(점 확대·막대 흐리게)에도
   *    쓰이는데, 라벨 위치를 못 재면(`measureInWindow` 실패) 말풍선만 못 띄우고 강조는
   *    그대로 되어야 한다.
   */
  const [popoverAt, setPopoverAt] = useState<{ x: number; y: number } | null>(
    null,
  );

  // 말풍선 오버레이가 덮는 영역. 라벨 위로 띄우려면 아래에서부터 재야 해서 높이가 필요하다.
  const [rootSize, setRootSize] = useState({ width: 0, height: 0 });
  const rootRef = useRef<View>(null);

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
    hasOlderOf,
    loadOlder,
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
  // 말풍선도 같이 닫는다 — 안 닫으면 다른 지표 위에 옛 값이 떠 있는다.
  useEffect(() => {
    setSelectedIndex(null);
    setPopoverAt(null);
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

  /**
   * 데이터가 갈리면 고른 칸을 버린다.
   *
   * 🔴 과거를 앞에 붙이면 **모든 인덱스가 그만큼 밀린다** — 3번이던 칸이 27번이 된다.
   *    안 지우면 말풍선이 열린 자리에 그대로 있으면서 조용히 **다른 시각의 값**을 보여준다.
   *    새로고침으로 점이 줄어도 같은 일이 난다.
   *
   * ⚠️ 위의 metric·range 이펙트를 대신하지 못한다. 둘 다 데이터가 없는 지표끼리 옮기면
   *    `history` 가 `undefined` 로 같아서 여기는 안 돈다.
   */
  useEffect(() => {
    setSelectedIndex(null);
    setPopoverAt(null);
  }, [history]);
  const summary = summaryOf(serverMetric);

  const chartPoints = useMemo(
    () => toChartPoints(history, serverInterval),
    [history, serverInterval],
  );

  const ammoniaPoints = useMemo(
    () => toAmmoniaPoints(history, serverInterval),
    [history, serverInterval],
  );

  // 지표 하나에 제목·단위·자리수가 한 묶음으로 있다(`METRICS`). 전에는 제목이 목업 파일에,
  // 단위·자리수가 이 파일에 따로 있어서 같은 지표를 두 곳에서 고쳐야 했다.
  const spec = METRICS[metric];

  // 네 탭 모두 실제 AI 요약을 쓴다. 표본이 0건인 지표는 서버가 지표에 맞는 안내 문구를
  // 내려준다("카메라 모듈이 연결되면 표시됩니다").
  const aiSummary = aiSummaryOf(serverMetric);

  // 🔴 활동량도 예외가 아니다 (S15P11E205-273). 예전에는 `metric === "activity" ||` 가
  //    앞에 붙어 있어서 목업 차트가 언제나 그려졌다. 실 데이터를 붙인 지금 그 예외를
  //    남겨 두면 데이터가 0행인데 빈 차트 틀이 그려진다.
  const hasData = (metric === "nh3" ? ammoniaPoints : chartPoints).length > 0;

  // 그래프를 왼쪽 끝까지 밀면 더 과거 한 페이지를 받아 앞에 붙인다.
  // `nextCursor` 가 없으면(=서버가 "여기가 끝") 아예 요청하지 않는다.
  const canLoadOlder = hasOlderOf(serverMetric, serverInterval);
  const handleLoadOlder = useCallback(
    () => loadOlder(serverMetric, serverInterval),
    [loadOlder, serverMetric, serverInterval],
  );

  /**
   * 눌린 칸의 말풍선 내용. 고른 게 없거나 새로고침으로 그 칸이 사라졌으면 `null`.
   *
   * 🔴 인덱스를 **지금 배열에서** 다시 꺼낸다. 점이 줄면 인덱스가 범위를 벗어날 수 있는데,
   *    그때는 말풍선이 사라지는 게 맞다 — 없는 칸의 옛 값을 계속 띄우면 안 된다.
   *
   * 지표마다 **답할 수 있는 질문이 다르다.** 수온·pH·활동량은 그 칸의 최고·평균·최저가
   * 있고, 암모니아는 등급 하나뿐이다(서버가 `level` 만 준다 — 평균 등급은 물리적 의미가
   * 없다). 억지로 한 모양으로 합치면 암모니아 칸에 "평균 경고" 같은 말이 만들어진다.
   */
  const popover = useMemo(() => {
    if (selectedIndex === null) return null;
    const { digits, unit } = METRICS[metric];
    const fmt = (v: number) => `${v.toFixed(digits)}${unit}`;

    if (metric === "nh3") {
      const p = ammoniaPoints[selectedIndex];
      if (!p) return null;
      return {
        title: p.at,
        // 등급은 색이 곧 뜻이다 — 띠·계단선과 같은 색을 쓴다.
        rows: [
          { label: "단계", value: p.level, valueColor: nh3ColorFor(p.level) },
        ],
      };
    }

    const p = chartPoints[selectedIndex];
    if (!p) return null;

    // 🔴 min·max 가 없으면 줄을 만들지 않는다. "최저 0" 을 띄우면 그래프와 다른 말을 한다.
    const rows =
      p.min === undefined || p.max === undefined
        ? [{ label: "평균", value: fmt(p.value) }]
        : [
            { label: "최고", value: fmt(p.max) },
            { label: "평균", value: fmt(p.value) },
            { label: "최저", value: fmt(p.min) },
          ];

    return { title: p.at, rows };
  }, [selectedIndex, metric, chartPoints, ammoniaPoints]);

  /**
   * 값 바는 **언제나 지난 24시간**이다. 시간↔일 을 바꿔도 안 바뀐다(서버 계약).
   *
   * ⚠️ 고른 칸의 값은 여기 넣지 않는다 — 상자 캡션이 "최근 24시간" 인 채로 다른 기간의
   *    숫자가 들어간다(`StatSummaryBar` 주석). 그 값은 말풍선이 맡는다.
   */
  const statItems: StatItem[] = useMemo(() => {
    const { digits, unit } = METRICS[metric];

    if (metric === "nh3") {
      const worst = ammoniaLevelLabel(summary?.worstLevel ?? null);
      return [
        {
          // 기간은 값 바 캡션이 "최근 24시간" 으로 한 번 말한다. 여기서 또 적으면 겹친다.
          label: "최고 단계",
          value: worst,
          valueColor: worst === "—" ? undefined : nh3ColorFor(worst),
        },
        {
          // 🔴 null 을 0 으로 바꾸지 않는다 (S15P11E205-273). 서버는 "측정을 못 했다" 를
          //    null 로, "측정했는데 한 번도 안 벗어났다" 를 0 으로 구분해서 준다
          //    (`countAmmoniaRisingEdges`). `?? 0` 으로 접으면 **센서가 죽은 어항에
          //    "정상 이탈 0회" 가 떠서 안전하다고 읽힌다** — 정확히 반대다.
          label: "정상 이탈",
          value:
            summary?.abnormalCount === null ||
            summary?.abnormalCount === undefined
              ? "—"
              : `${summary.abnormalCount}회`,
        },
      ];
    }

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

  // 카드가 그래프에 내주는 높이. 패딩을 빼주지 않으면 차트가 카드를 넘겨 x축 라벨이 잘린다.
  const chartHeight = Math.max(
    chartCardHeight - CARD_PADDING_TOP - CARD_PADDING_BOTTOM,
    0,
  );

  /**
   * 라벨이 눌렸다. 같은 칸을 다시 누르면 말풍선을 닫는다.
   *
   * 🔴 라벨의 창 좌표를 **이 화면 기준으로 바꿔서** 들고 있는다. 말풍선은 padding 없는
   *    `root` 위에 절대배치되는데, RN 의 절대배치 원점은 부모의 padding 안쪽이라
   *    창 좌표를 그대로 쓰면 화면 여백만큼 어긋난다. 두 좌표를 같은 창 기준으로 빼면
   *    상태바 높이 같은 것도 자연히 상쇄된다.
   */
  const handleSelect = useCallback(
    (index: number, anchor: LabelAnchor | null) => {
      // 🔴 `setSelectedIndex` 의 업데이터 안에서 판단하면 안 된다 — 그 함수는 다음 렌더에
      //    가서야 불리므로, 바로 뒤에서 결과를 읽으면 언제나 "닫는 게 아니다" 가 나온다.
      const closing = selectedIndex === index;
      setSelectedIndex(closing ? null : index);

      if (closing || !anchor) return setPopoverAt(null);

      rootRef.current?.measureInWindow((rootX, rootY) =>
        setPopoverAt({
          x: anchor.x - rootX + anchor.width / 2,
          y: anchor.y - rootY,
        }),
      );
    },
    // 지금 고른 칸을 봐야 "다시 누른 것" 인지 알 수 있다. 빼면 언제나 옛 값(null)을 보고
    // 같은 라벨을 두 번 눌러도 안 닫힌다.
    [selectedIndex],
  );

  const dismissPopover = useCallback(() => {
    setSelectedIndex(null);
    setPopoverAt(null);
  }, []);

  function handleChartCardLayout(e: LayoutChangeEvent) {
    setChartCardHeight(e.nativeEvent.layout.height);
  }

  function handleRootLayout(e: LayoutChangeEvent) {
    const { width, height } = e.nativeEvent.layout;
    setRootSize({ width, height });
  }

  return (
    // 🔴 padding 이 없는 바깥 View 다. 말풍선 오버레이의 좌표 원점이 되기 때문에,
    //    여기에 여백을 주면 눌린 라벨 위치와 그만큼 어긋난다. 여백은 안쪽 `screen` 이 갖는다.
    <View ref={rootRef} style={styles.root} onLayout={handleRootLayout}>
      <View style={[styles.screen, { paddingTop: insets.top + 16 }]}>
        <Header />

        <GraphTabs tabs={GRAPH_TABS} active={metric} onChange={setMetric} />

        <View style={styles.chartHeaderRow}>
          <Text style={styles.chartTitle} numberOfLines={1}>
            {spec.titles[range]}
          </Text>
          <RefreshRow
            updatedAt={updatedAt}
            loading={loading}
            onRefresh={handleRefresh}
          />
          <View style={{ flex: 1 }} />
          <RangeToggle value={range} onChange={setRange} />
        </View>

        {/* 카드 안에는 그래프만 있다. 고른 칸의 값은 그 라벨 위에 말풍선으로 뜬다
            (`PointPopover`) — 카드 안에 자리를 잡아 두면 아무것도 안 골랐을 때
            빈 띠가 제목과 그래프를 벌려 놓는다. */}
        <View style={styles.chartCard} onLayout={handleChartCardLayout}>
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
                canLoadOlder={canLoadOlder}
                onLoadOlder={handleLoadOlder}
              />
            ) : metric === "nh3" ? (
              <AmmoniaChart
                key={range}
                points={ammoniaPoints}
                height={chartHeight}
                selectedIndex={selectedIndex}
                onSelect={handleSelect}
                canLoadOlder={canLoadOlder}
                onLoadOlder={handleLoadOlder}
              />
            ) : (
              <TrendLineChart
                key={`${metric}-${range}`}
                points={chartPoints}
                unit={spec.unit}
                digits={spec.digits}
                height={chartHeight}
                selectedIndex={selectedIndex}
                onSelect={handleSelect}
                canLoadOlder={canLoadOlder}
                onLoadOlder={handleLoadOlder}
              />
            ))}
        </View>

        <StatSummaryBar items={statItems} />

        {/* 높이는 여기서 고정한다(차트가 요약 도착에 밀리지 않게). 넘치는 글은
            카드 안에서 스크롤된다 — 이 화면 자체는 스크롤되지 않는다. */}
        <View style={{ height: AI_SUMMARY_MAX_HEIGHT }}>
          <AiSummaryCard text={aiSummary} scrollable />
        </View>
      </View>

      {/* 화면 전체를 덮으므로 뜬 동안에만 그린다. 늘 깔아 두면 안 보이는 판이 차트
          위에 얹혀 x축 라벨이 안 눌린다. */}
      {popover && popoverAt && rootSize.width > 0 && (
        <PointPopover
          anchor={popoverAt}
          bounds={rootSize}
          title={popover.title}
          rows={popover.rows}
          onDismiss={dismissPopover}
        />
      )}
    </View>
  );
}

const styles = StyleSheet.create({
  // 🔴 여백을 주지 마라. 말풍선 오버레이의 좌표 원점이다(`handleSelect` 주석).
  root: {
    flex: 1,
    backgroundColor: colors.bg,
  },

  screen: {
    flex: 1,
    paddingHorizontal: 16,
    paddingBottom: 12,
  },

  chartHeaderRow: {
    flexDirection: "row",
    alignItems: "center",
    gap: 8,
    marginBottom: 6,
  },

  // 테두리를 두지 않는다. 안에 이미 축과 눈금선이라는 선이 많아서, 바깥 테두리까지 있으면
  // 선이 겹겹이 쌓여 그래프가 답답해진다. 카드는 여백으로만 구분한다.
  chartCard: {
    flex: 1,
    backgroundColor: colors.bg,
    borderRadius: 16,
    // ⚠️ 좌우 값을 바꾸면 graph-layout 의 CARD_PADDING 도 같이 고쳐야 한다 —
    //    차트가 그 상수로 자기 폭을 계산한다(합이 안 맞으면 오른쪽이 뜬다).
    paddingHorizontal: 6,
    // 🔴 위의 CARD_PADDING_* 와 같은 값이어야 한다. 갈리면 차트가 잘리거나 빈 띠가 남는다.
    paddingTop: CARD_PADDING_TOP,
    paddingBottom: CARD_PADDING_BOTTOM,
    overflow: "hidden",
  },

  chartTitle: {
    fontSize: 15,
    fontFamily: "Pretendard-Bold",
    color: colors.text,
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
