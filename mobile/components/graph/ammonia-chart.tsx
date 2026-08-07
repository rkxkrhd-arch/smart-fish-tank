import { useEffect, useRef } from "react";
import {
  ScrollView,
  StyleSheet,
  useWindowDimensions,
  View,
} from "react-native";
import Svg, { Circle, G, Line, Polyline } from "react-native-svg";

import { XAxisLabelButton } from "@/components/graph/x-axis-label-button";
import { Text } from "@/components/text";
import { colors } from "@/constants/theme";
import {
  NH3_LEVELS,
  Nh3Point,
  nh3ColorFor,
  nh3LevelIndex,
} from "@/constants/graph-mock";
import {
  CARD_PADDING,
  chartHeights,
  CHART_OVERFLOW_TOP,
  GIFTED_X_AXIS_EXTRA,
  POINT_SPACING,
  SCREEN_PADDING,
  Y_AXIS_WIDTH,
} from "@/constants/graph-layout";

const INITIAL_SPACING = 12;
const END_SPACING = 20;

/**
 * 그래프 위쪽 여백.
 *
 * 수온·pH 차트(gifted-charts)는 값 라벨이 잘리지 않도록 overflowTop 만큼 아래에서
 * 시작한다. 그 값과 **같아야** 탭을 옮겼을 때 축 위치가 그대로다 — 예전에 20 으로
 * 따로 적어 뒀다가 암모니아 축만 6dp 낮게 시작했다. 정본은 graph-layout 이다.
 */
const OVERFLOW_TOP = CHART_OVERFLOW_TOP;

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
}: {
  points: Nh3Point[];
  height: number;
  /** 지금 고른 칸의 인덱스. 근거는 {@link TrendLineChart} 의 같은 prop 과 같다. */
  selectedIndex: number | null;
  onSelect: (index: number, point: Nh3Point) => void;
}) {
  const scrollRef = useRef<ScrollView>(null);
  const contentWidth =
    INITIAL_SPACING + (points.length - 1) * POINT_SPACING + END_SPACING;
  const { width } = useWindowDimensions();
  const viewportWidth = width - SCREEN_PADDING - CARD_PADDING - Y_AXIS_WIDTH;

  // 배경(단계 띠·가로 눈금선)은 점이 몇 개든 카드 폭을 다 채운다.
  // 수온·pH 차트는 점 개수와 무관하게 눈금선이 끝까지 가는데, 여기만 점 개수만큼
  // 짧게 그리면 탭을 옮길 때 그래프 틀이 달라 보인다.
  const plotWidth = Math.max(contentWidth, viewportWidth);

  // 수온·pH 차트와 축 위치를 맞추려면 gifted-charts 가 아래에 더 잡는 만큼 빼야 한다.
  const plotHeight = chartHeights(height).plotHeight - GIFTED_X_AXIS_EXTRA;
  const rowHeight = plotHeight / NH3_LEVELS.length;

  useEffect(() => {
    scrollRef.current?.scrollToEnd({ animated: false });
  }, [points]);

  const yForLevel = (level: Nh3Point["level"]) =>
    plotHeight - (nh3LevelIndex(level) + 0.5) * rowHeight;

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
          style={{ width: viewportWidth, height }}
          contentContainerStyle={{ width: plotWidth }}
        >
          <View style={{ width: plotWidth, height }}>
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
                  onPress={() => onSelect(i, p)}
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
    marginTop: OVERFLOW_TOP,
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
    height: 16,
  },

  // 자리만 잡는다 — 글자 모양(크기·굵기·고른 칸 색)은 `XAxisLabelButton` 이 정한다.
  // 두 곳에서 정하면 수온·pH 탭과 글자가 미묘하게 어긋난다.
  xLabel: {
    position: "absolute",
    width: 36,
    height: 16,
  },
});
