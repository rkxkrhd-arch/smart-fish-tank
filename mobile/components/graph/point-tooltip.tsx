import { StyleSheet, View } from "react-native";

import { Text } from "@/components/text";
import { colors } from "@/constants/theme";
import { ChartPoint } from "@/constants/graph-mock";

/**
 * 그래프를 짚었을 때 그 칸의 최고·평균·최저를 보여주는 말풍선 (S15P11E205-273).
 *
 * ## 🔴 왜 필요한가
 *
 * 화면의 통계 바는 **언제나 지난 24시간**이고 시간↔일 토글로도 바뀌지 않는다(서버 계약).
 * 그래서 "지금 보고 있는 이 시간대의 최저·최고" 를 알 방법이 그래프 어디에도 없었다 —
 * 선은 평균만 그린다.
 *
 * 서버는 버킷마다 `min`·`max`·`count` 를 **처음부터 내려주고 있었고** 화면이 그것을 버렸다
 * (`graph-adapter.toChartPoints`). 그래서 이 기능에 새 API 도, 새 요청도 필요하지 않다.
 *
 * ## 없는 값은 줄을 만들지 않는다
 *
 * 목업 데이터에는 `min`·`max` 가 없다. 그때 "최저 0" 을 띄우면 그래프와 다른 말을 하게 되므로
 * 평균 한 줄만 보여준다. 표본 수도 마찬가지다.
 *
 * ## 암모니아에는 쓰지 않는다
 *
 * 등급형은 최저·평균이 **구조적으로 없다**(`GraphPoint.level` 하나만 온다). 평균 등급은
 * 물리적 의미가 없어서 서버가 아예 만들지 않는다 — 그 탭은 "그 시간 최고 등급" 을 이미
 * 계단선으로 보여주고 있어서 말풍선이 더 알려줄 것이 없다.
 */
export function PointTooltip({
  point,
  unit,
  digits,
}: {
  point: ChartPoint;
  /** 값에 붙일 단위. 없으면 빈 문자열이다 */
  unit: string;
  /** 소수 자리수. 활동량은 0, 수온·pH 는 2 */
  digits: number;
}) {
  const fmt = (v: number) => `${v.toFixed(digits)}${unit}`;
  const hasRange = point.max !== undefined && point.min !== undefined;

  return (
    <View style={styles.bubble}>
      {!!point.at && <Text style={styles.at}>{point.at}</Text>}

      {hasRange ? (
        <View style={styles.row}>
          <Cell label="최고" value={fmt(point.max as number)} />
          <Cell label="평균" value={fmt(point.value)} />
          <Cell label="최저" value={fmt(point.min as number)} />
        </View>
      ) : (
        <Text style={styles.value}>{fmt(point.value)}</Text>
      )}

      {point.count !== undefined && (
        <Text style={styles.count}>표본 {point.count}건</Text>
      )}
    </View>
  );
}

function Cell({ label, value }: { label: string; value: string }) {
  return (
    <View style={styles.cell}>
      <Text style={styles.cellLabel}>{label}</Text>
      <Text style={styles.value}>{value}</Text>
    </View>
  );
}

/**
 * 말풍선 폭.
 *
 * 세 칸이 들어가야 해서 고정값이다. gifted-charts 의 `pointerConfig` 는 말풍선을 포인터
 * 기준으로 배치하므로, 폭을 알아야 화면 밖으로 나가지 않게 밀어줄 수 있다
 * (`pointerLabelWidth` 에 같은 값을 준다).
 */
export const TOOLTIP_WIDTH = 148;

const styles = StyleSheet.create({
  bubble: {
    width: TOOLTIP_WIDTH,
    backgroundColor: colors.bg,
    borderRadius: 10,
    borderWidth: 1,
    borderColor: colors.border,
    paddingVertical: 8,
    paddingHorizontal: 10,
    gap: 4,
    // 그래프 선 위에 떠야 읽힌다. 안드로이드는 elevation 을 따로 본다.
    shadowColor: "#000",
    shadowOpacity: 0.12,
    shadowRadius: 8,
    shadowOffset: { width: 0, height: 2 },
    elevation: 4,
  },

  at: {
    fontSize: 10,
    color: colors.textMuted,
    textAlign: "center",
  },

  row: {
    flexDirection: "row",
  },

  cell: {
    flex: 1,
    alignItems: "center",
  },

  cellLabel: {
    fontSize: 9,
    color: colors.textMuted,
  },

  value: {
    fontSize: 11,
    fontFamily: "Pretendard-SemiBold",
    color: colors.text,
    textAlign: "center",
  },

  count: {
    fontSize: 9,
    color: colors.textMuted,
    textAlign: "center",
  },
});
