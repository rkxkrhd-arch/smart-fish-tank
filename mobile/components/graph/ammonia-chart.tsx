import { useEffect, useRef } from "react";
import {
  ScrollView,
  StyleSheet,
  useWindowDimensions,
  View,
} from "react-native";
import Svg, { Circle, G, Line, Polyline } from "react-native-svg";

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
  POINT_SPACING,
  SCREEN_PADDING,
  Y_AXIS_WIDTH,
} from "@/constants/graph-layout";

const INITIAL_SPACING = 12;
const END_SPACING = 20;

function isMomentary(points: Nh3Point[], i: number) {
  if (points[i].level === "정상") return false;
  const prevNormal = i === 0 || points[i - 1].level === "정상";
  const nextNormal = i === points.length - 1 || points[i + 1].level === "정상";
  return prevNormal && nextNormal;
}

function xOf(i: number) {
  return INITIAL_SPACING + i * POINT_SPACING;
}

export function AmmoniaChart({
  points,
  height,
}: {
  points: Nh3Point[];
  height: number;
}) {
  const scrollRef = useRef<ScrollView>(null);
  const contentWidth =
    INITIAL_SPACING + (points.length - 1) * POINT_SPACING + END_SPACING;
  const { width } = useWindowDimensions();
  const viewportWidth = width - SCREEN_PADDING - CARD_PADDING - Y_AXIS_WIDTH;

  const { plotHeight } = chartHeights(height);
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
          contentContainerStyle={{ width: contentWidth }}
        >
          <View style={{ width: contentWidth, height }}>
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

            <Svg width={contentWidth} height={plotHeight}>
              {points.map((_, i) => (
                <Line
                  key={i}
                  x1={xOf(i)}
                  y1={0}
                  x2={xOf(i)}
                  y2={plotHeight}
                  stroke={colors.border}
                  strokeWidth={1}
                />
              ))}

              {[1, 2, 3].map((i) => (
                <Line
                  key={`divider-${i}`}
                  x1={0}
                  y1={plotHeight - i * rowHeight}
                  x2={contentWidth}
                  y2={plotHeight - i * rowHeight}
                  stroke={colors.border}
                  strokeWidth={1}
                />
              ))}

              <Line
                x1={0}
                y1={plotHeight - 1}
                x2={contentWidth}
                y2={plotHeight - 1}
                stroke={colors.text}
                strokeWidth={1}
              />

              {runs.map((run, i) => {
                const y = yForLevel(run.level);
                const prevRun = runs[i - 1];
                const adjacent = prevRun && prevRun.end === run.start - 1;
                return (
                  <G key={i}>
                    {adjacent && (
                      <Line
                        x1={xOf(run.start)}
                        y1={yForLevel(prevRun.level)}
                        x2={xOf(run.start)}
                        y2={y}
                        stroke={nh3ColorFor(run.level)}
                        strokeWidth={2.5}
                      />
                    )}
                    <Polyline
                      points={`${xOf(run.start)},${y} ${xOf(run.end)},${y}`}
                      fill="none"
                      stroke={nh3ColorFor(run.level)}
                      strokeWidth={2.5}
                      strokeLinecap="round"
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

            <View style={[styles.xAxisRow, { top: plotHeight + 5 }]}>
              {points.map((p, i) => (
                <Text
                  key={i}
                  style={[
                    styles.xLabel,
                    { left: xOf(i) - 18 },
                    p.isAnchor ? styles.xLabelAnchor : null,
                  ]}
                >
                  {p.label}
                </Text>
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
  },

  zoneLabel: {
    fontSize: 10,
    fontFamily: "Pretendard-SemiBold",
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

  xLabel: {
    position: "absolute",
    width: 36,
    textAlign: "center",
    fontSize: 10,
    color: colors.text,
  },

  xLabelAnchor: {
    fontFamily: "Pretendard-SemiBold",
  },
});
