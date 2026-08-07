import { useEffect, useRef } from "react";
import {
  ScrollView,
  StyleSheet,
  useWindowDimensions,
  View,
} from "react-native";
import Svg, { Circle, G, Line, Polyline } from "react-native-svg";

import {
  LabelAnchor,
  XAxisLabelButton,
} from "@/components/graph/x-axis-label-button";
import { Text } from "@/components/text";
import { colors } from "@/constants/theme";
import {
  NH3_LEVELS,
  Nh3Point,
  nh3ColorFor,
  nh3LevelIndex,
} from "@/constants/graph-metrics";
import {
  CHART_OVERFLOW_TOP,
  chartHeights,
  chartViewportWidth,
  GIFTED_X_AXIS_EXTRA,
  POINT_SPACING,
  X_AXIS_LABEL_HEIGHT,
  Y_AXIS_WIDTH,
} from "@/constants/graph-layout";
import { useOlderPage } from "@/components/graph/use-older-page";

const INITIAL_SPACING = 12;
const END_SPACING = 20;

/**
 * 맨 위 띠("위험") 와 카드 위 끝 사이의 여백.
 *
 * 값 라벨이 없는 차트라 자리를 크게 비울 이유가 없다. 맨 위 눈금선이 카드 모서리에
 * 붙어 보이지 않을 만큼만 준다.
 */
const NH3_TOP_INSET = 8;

/**
 * 정상 구간 사이에 한 칸만 튄 이상값인가. 이런 점은 계단선 대신 말풍선으로 짚어준다.
 *
 * 양옆에 실제로 점이 있어야 한다. 끝점은 이웃이 없는 것이지 정상인 게 아니라서,
 * 이걸 빼먹으면 점이 하나뿐인 일 단위 그래프가 통째로 말풍선이 되어 버린다.
 */
function isMomentary(points: Nh3Point[], i: number) {
  if (points[i].level === "정상") return false;
  const prevNormal = i > 0 && points[i - 1].level === "정상";
  const nextNormal = i < points.length - 1 && points[i + 1].level === "정상";
  return prevNormal && nextNormal;
}

function xOf(i: number) {
  return INITIAL_SPACING + i * POINT_SPACING;
}

export function AmmoniaChart({
  points,
  height,
  selectedIndex,
  onSelect,
  canLoadOlder,
  onLoadOlder,
}: {
  points: Nh3Point[];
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
  // 스크롤 참조를 훅이 들고 있다 — 과거를 앞에 붙인 뒤 위치를 밀어주려면 같은 것을
  // 써야 한다. 여기서 따로 만들면 훅이 밀어주는 대상이 화면의 그것이 아니게 된다.
  const older = useOlderPage({
    count: points.length,
    canLoadOlder,
    onLoadOlder,
  });
  const scrollRef = older.scrollRef;

  const contentWidth =
    INITIAL_SPACING + (points.length - 1) * POINT_SPACING + END_SPACING;
  const { width } = useWindowDimensions();
  const viewportWidth = chartViewportWidth(width);

  // 배경(단계 띠·가로 눈금선)은 점이 몇 개든 카드 폭을 다 채운다.
  // 수온·pH 차트는 점 개수와 무관하게 눈금선이 끝까지 가는데, 여기만 점 개수만큼
  // 짧게 그리면 탭을 옮길 때 그래프 틀이 달라 보인다.
  const plotWidth = Math.max(contentWidth, viewportWidth);

  /**
   * x축 선이 놓이는 자리. 수온·pH 차트(gifted-charts)가 축을 그리는 높이와 같다 —
   * gifted 가 아래에 더 잡는 몫(`GIFTED_X_AXIS_EXTRA`)까지 반영한 값이다.
   *
   * 🔴 **이 값은 건드리지 않는다.** 네 탭의 축이 같은 자리에 있어야 탭을 옮겨도
   *    그래프 틀이 그대로다.
   */
  const axisBottom =
    CHART_OVERFLOW_TOP + chartHeights(height).plotHeight - GIFTED_X_AXIS_EXTRA;

  /**
   * 그래프 면 높이. 축은 그대로 두고 **위쪽만** 끌어올린다.
   *
   * 🔴 다른 탭의 위 여백(`CHART_OVERFLOW_TOP`, 26dp)을 그대로 쓰면 안 된다. 그 자리는
   *    점·막대에 붙는 값 라벨이 쓰는 공간인데, 등급형인 이 차트는 값 라벨이 없다 —
   *    26dp 가 통째로 빈 띠로 남아 **제목과 그래프 사이만 벌어져 보였다.**
   */
  const plotHeight = axisBottom - NH3_TOP_INSET;

  /**
   * 위 여백 아래로 남는 높이. 스크롤 영역이 이만큼만 차지해야 한다.
   *
   * 🔴 여기에 `height` 를 그대로 쓰면 위 여백만큼 카드를 넘긴다. 넘친 만큼은
   *    `overflow: hidden` 이 잘라내는데, 그 자리가 하필 x축 라벨 바로 아래다.
   */
  const bodyHeight = height - NH3_TOP_INSET;
  const rowHeight = plotHeight / NH3_LEVELS.length;

  // 🔴 예전에는 `points` 가 바뀔 때마다 무조건 끝으로 보냈다. 과거를 앞에 붙이는 지금
  //    그대로 두면 **한 페이지 받아올 때마다 현재로 튕겨 나간다** — 왼쪽으로 못 간다.
  //    최신부터 보여주는 건 처음 한 번(과거를 받기 전)뿐이다.
  useEffect(() => {
    if (older.scrollToEnd) scrollRef.current?.scrollToEnd({ animated: false });
  }, [points, older.scrollToEnd]);

  const yForLevel = (level: Nh3Point["level"]) =>
    plotHeight - (nh3LevelIndex(level) + 0.5) * rowHeight;

  // 고른 칸. 새로고침으로 점이 줄면 인덱스가 범위를 벗어날 수 있어 그대로 꺼내 확인한다.
  const selected = selectedIndex === null ? undefined : points[selectedIndex];

  const runs: { start: number; end: number; level: Nh3Point["level"] }[] = [];
  points.forEach((p, i) => {
    if (isMomentary(points, i)) return;
    const last = runs[runs.length - 1];
    if (last && last.level === p.level && last.end === i - 1) {
      last.end = i;
    } else {
      runs.push({ start: i, end: i, level: p.level });
    }
  });

  return (
    <View>
      <View style={styles.chartRow}>
        <View
          style={{
            width: Y_AXIS_WIDTH,
            height: plotHeight,
            borderRightWidth: 1,
            borderRightColor: colors.text,
          }}
        >

          {[...NH3_LEVELS].reverse().map((z) => (
            <View
              key={z.level}
              style={{
                height: rowHeight,
                justifyContent: "center",
                alignItems: "flex-end",
              }}
            >
              <Text style={[styles.zoneLabel, { color: z.color }]}>
                {z.level}
              </Text>
            </View>
          ))}
        </View>

        <ScrollView
          ref={scrollRef}
          horizontal
          showsHorizontalScrollIndicator={false}
          nestedScrollEnabled
          onScroll={older.handleScroll}
          scrollEventThrottle={16}
          style={{ width: viewportWidth, height: bodyHeight }}
          contentContainerStyle={{ width: plotWidth }}
        >
          <View style={{ width: plotWidth, height: bodyHeight }}>
            {NH3_LEVELS.map((z, i) => (
              <View
                key={z.level}
                style={{
                  position: "absolute",
                  left: 0,
                  right: 0,
                  top: plotHeight - (i + 1) * rowHeight,
                  height: rowHeight,
                  backgroundColor: z.color,
                  opacity: 0.14,
                }}
              />
            ))}

            <Svg width={plotWidth} height={plotHeight}>
              {/* 세로 안내선은 축에서 값까지만. 수온·pH 차트(verticalLinesUptoDataPoint)와
                  같은 모양이어야 탭을 옮겨도 같은 그래프로 읽힌다. */}
              {points.map((p, i) => (
                <Line
                  key={i}
                  x1={xOf(i)}
                  y1={yForLevel(p.level)}
                  x2={xOf(i)}
                  y2={plotHeight}
                  stroke={colors.border}
                  strokeWidth={1}
                />
              ))}

              {/* 4는 맨 위 눈금선. 수온·pH 차트도 최상단에 눈금선이 있다. */}
              {[1, 2, 3, 4].map((i) => (
                <Line
                  key={`divider-${i}`}
                  x1={0}
                  y1={plotHeight - i * rowHeight}
                  x2={plotWidth}
                  y2={plotHeight - i * rowHeight}
                  stroke={colors.border}
                  strokeWidth={1}
                />
              ))}

              <Line
                x1={0}
                y1={plotHeight - 1}
                x2={plotWidth}
                y2={plotHeight - 1}
                stroke={colors.text}
                strokeWidth={1}
              />

              {runs.map((run, i) => {
                const y = yForLevel(run.level);
                const prevRun = runs[i - 1];
                const adjacent = prevRun && prevRun.end === run.start - 1;

                // 한 점은 한 시간(또는 하루)을 대표한다. 점 위치에만 선을 그으면
                // 한 칸짜리 구간이 길이 0이 되어 세로선만 남는다. 칸 전체를 채운다.
                const left = Math.max(xOf(run.start) - POINT_SPACING / 2, 0);
                const right = Math.min(
                  xOf(run.end) + POINT_SPACING / 2,
                  contentWidth,
                );

                return (
                  <G key={i}>
                    {adjacent && (
                      <Line
                        x1={left}
                        y1={yForLevel(prevRun.level)}
                        x2={left}
                        y2={y}
                        stroke={nh3ColorFor(run.level)}
                        strokeWidth={2.5}
                      />
                    )}
                    <Polyline
                      points={`${left},${y} ${right},${y}`}
                      fill="none"
                      stroke={nh3ColorFor(run.level)}
                      strokeWidth={2.5}
                      strokeLinecap="butt"
                    />
                  </G>
                );
              })}

              {points.map((p, i) => {
                if (!isMomentary(points, i)) return null;
                const x = xOf(i);
                const y = yForLevel(p.level);
                return (
                  <Circle
                    key={i}
                    cx={x}
                    cy={y}
                    r={5}
                    fill={nh3ColorFor(p.level)}
                    stroke={colors.white}
                    strokeWidth={1.5}
                  />
                );
              })}

              {/* 🔴 고른 칸을 그래프 위에도 짚어준다. 수온·pH 는 점이 커지고 활동량은 나머지
                  막대가 흐려지는데, 이 탭만 x축 글자 색이 바뀔 뿐이라 **계단선의 어디를
                  눌렀는지 찾을 수 없었다** — 한 등급이 여러 칸에 걸쳐 한 줄로 이어져서
                  더 그렇다. */}
              {selected && selectedIndex !== null && (
                <G>
                  <Line
                    x1={xOf(selectedIndex)}
                    y1={yForLevel(selected.level)}
                    x2={xOf(selectedIndex)}
                    y2={plotHeight}
                    stroke={nh3ColorFor(selected.level)}
                    strokeWidth={1.5}
                  />
                  <Circle
                    cx={xOf(selectedIndex)}
                    cy={yForLevel(selected.level)}
                    r={5.5}
                    fill={colors.white}
                    stroke={nh3ColorFor(selected.level)}
                    strokeWidth={2.5}
                  />
                </G>
              )}
            </Svg>

            {points.map((p, i) => {
              if (!isMomentary(points, i)) return null;
              const x = xOf(i);
              const y = yForLevel(p.level);
              return (
                <View
                  key={i}
                  style={[
                    styles.callout,
                    {
                      left: Math.min(Math.max(x - 22, 0), contentWidth - 44),
                      top: Math.max(y - 26, 0),
                      backgroundColor: nh3ColorFor(p.level),
                    },
                  ]}
                >
                  <Text style={styles.calloutText}>{p.level}</Text>
                </View>
              );
            })}

            {/* 🔴 라벨을 눌러 그 칸의 등급을 본다 — 수온·pH·활동량과 같은 방식이다
                (`XAxisLabelButton`). 예전에는 이 탭만 누를 곳이 없어서, 값 줄 자리가
                빈 채로 남아 그래프가 아래로 밀린 것처럼 보였다. */}
            <View style={[styles.xAxisRow, { top: plotHeight + 5 }]}>
              {points.map((p, i) => (
                <XAxisLabelButton
                  key={i}
                  label={p.label}
                  isAnchor={p.isAnchor}
                  selected={i === selectedIndex}
                  onPress={(anchor) => onSelect(i, anchor)}
                  style={[styles.xLabel, { left: xOf(i) - 18 }]}
                />
              ))}
            </View>
          </View>
        </ScrollView>
      </View>
    </View>
  );
}

const styles = StyleSheet.create({
  chartRow: {
    flexDirection: "row",
    marginTop: NH3_TOP_INSET,
  },

  // 이 탭의 y축이다 — 수온·pH·활동량의 눈금 숫자와 같은 굵기여야 탭을 옮겨도 축이 같아 보인다.
  zoneLabel: {
    fontSize: 10,
    fontFamily: "Pretendard-Bold",
    paddingRight: 6,
  },

  callout: {
    position: "absolute",
    borderRadius: 6,
    paddingHorizontal: 6,
    paddingVertical: 3,
    width: 44,
    alignItems: "center",
  },

  calloutText: {
    color: colors.white,
    fontSize: 10,
    fontFamily: "Pretendard-SemiBold",
  },

  xAxisRow: {
    position: "absolute",
    left: 0,
    right: 0,
    height: X_AXIS_LABEL_HEIGHT,
  },

  // 자리만 잡는다 — 글자 모양(크기·굵기·고른 칸 색)은 `XAxisLabelButton` 이 정한다.
  // 두 곳에서 정하면 수온·pH 탭과 글자가 미묘하게 어긋난다.
  xLabel: {
    position: "absolute",
    width: 36,
    height: X_AXIS_LABEL_HEIGHT,
  },
});
