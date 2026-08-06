import { StyleSheet, View } from "react-native";

import { Text } from "@/components/text";
import { colors } from "@/constants/theme";
import { ChartPoint, Nh3Level, nh3ColorFor } from "@/constants/graph-mock";

/**
 * 고른 칸의 최고·평균·최저를 보여주는 한 줄 (S15P11E205-276).
 *
 * ## 🔴 왜 말풍선이 아닌가
 *
 * 예전에는 gifted-charts 의 `pointerConfig` 로 만든 **떠다니는 말풍선**이었다
 * (S15P11E205-273). 두 가지가 걸렸다.
 *
 * 1. **가로 스크롤을 먹었다.** 차트가 가로 ScrollView 안에 있는데 포인터가 누른 채 끌기를
 *    가져가서, 그래프를 넘기려고 밀면 말풍선만 따라다니고 화면이 움직이지 않았다.
 * 2. **폭이 고정이었다.** 포인터 말풍선은 배치를 위해 폭을 미리 알려줘야 해서(148dp)
 *    세 칸에 단위까지 넣으면 `7.74°C` 가 줄바꿈됐다.
 *
 * 지금은 x축 라벨을 눌러 고르고(스크롤과 겹치지 않는 짧은 탭) 값은 차트 **위 고정 자리**에
 * 뜬다. 손가락에 가릴 일이 없고 폭이 카드 전체라 단위를 붙여도 한 줄에 들어간다.
 *
 * ## 자리를 항상 차지한다
 *
 * 고른 것이 없어도 높이를 비워 둔다. 눌렀을 때 이 줄이 생기면 그만큼 차트가 줄어들어
 * **그래프가 발밑에서 움찔한다** — 방금 누른 지점이 손가락 아래에서 옮겨간다.
 *
 * ## 없는 값은 줄을 만들지 않는다
 *
 * 목업 데이터에는 `min`·`max` 가 없다. 그때 "최저 0" 을 띄우면 그래프와 다른 말을 하게 되므로
 * 평균 하나만 보여준다.
 *
 * 🔴 **표본 수는 보여주지 않는다.** 사용자가 판단에 쓸 수 있는 값이 아니고(몇 건이 모여야
 *    믿을 만한지는 화면이 답해주지 않는다) 한 줄을 두 줄로 만들었다.
 */
/**
 * 이 줄에 띄울 내용.
 *
 * 지표마다 **답할 수 있는 질문이 다르다.** 수온·pH·활동량은 그 칸의 최고·평균·최저가 있고,
 * 암모니아는 등급 하나뿐이다(서버가 `level` 만 준다 — 평균 등급은 물리적 의미가 없다).
 * 억지로 한 모양으로 합치면 암모니아 칸에 "평균 경고" 같은 말이 만들어진다.
 */
export type PointDetail =
  | { kind: "range"; point: ChartPoint }
  | { kind: "level"; at?: string; level: Nh3Level };

export function PointDetailBar({
  detail,
  unit,
  digits,
  /** 그릴 점이 하나라도 있는가. 없으면 누를 x축 라벨도 없다. */
  hasData = true,
}: {
  detail: PointDetail | null;
  /** 값에 붙일 단위. 없으면 빈 문자열이다 */
  unit: string;
  /** 소수 자리수. 활동량은 0, 수온·pH 는 2 */
  digits: number;
  hasData?: boolean;
}) {
  const fmt = (v: number) => `${v.toFixed(digits)}${unit}`;

  // 🔴 데이터가 없는 탭에서도 **자리는 남긴다.** 탭을 옮길 때마다 차트 높이가 바뀌면
  //    그래프 틀이 출렁인다 — 네 탭의 축이 같은 자리에 있어야 값을 눈으로 비교한다.
  //
  //    대신 안내 문구는 지운다. 누를 x축 라벨 자체가 없어서, "아래 시각을 누르면" 이
  //    빈 차트 위에 떠 있으면 눌러도 안 되는 곳을 누르게 만든다.
  if (!hasData) return <View style={styles.bar} />;

  if (detail === null) {
    return (
      <View style={styles.bar}>
        <Text style={styles.hint}>아래 시각을 누르면 그 시간대의 값이 보여요</Text>
      </View>
    );
  }

  if (detail.kind === "level") {
    return (
      <View style={styles.bar}>
        {!!detail.at && (
          <Text style={styles.at} numberOfLines={1}>
            {detail.at}
          </Text>
        )}

        {/* 등급은 색이 곧 뜻이다 — 띠·계단선과 같은 색을 쓴다. */}
        <Text
          style={[styles.stats, { color: nh3ColorFor(detail.level) }]}
          numberOfLines={1}
        >
          {detail.level}
        </Text>
      </View>
    );
  }

  const { point } = detail;
  const hasRange = point.max !== undefined && point.min !== undefined;

  return (
    <View style={styles.bar}>
      {!!point.at && (
        <Text style={styles.at} numberOfLines={1}>
          {point.at}
        </Text>
      )}

      <Text style={styles.stats} numberOfLines={1}>
        {hasRange
          ? `최고 ${fmt(point.max as number)} · 평균 ${fmt(point.value)} · 최저 ${fmt(point.min as number)}`
          : `평균 ${fmt(point.value)}`}
      </Text>
    </View>
  );
}

/**
 * 이 줄이 차지하는 높이. **차트 높이에서 빼야 한다**(`graph.tsx`).
 *
 * 빼지 않으면 차트가 카드를 넘겨 x축 라벨이 잘린다 — 라벨이 곧 누르는 자리라 그러면
 * 값을 볼 방법이 없어진다.
 */
export const POINT_DETAIL_HEIGHT = 26;

const styles = StyleSheet.create({
  bar: {
    height: POINT_DETAIL_HEIGHT,
    flexDirection: "row",
    alignItems: "center",
    gap: 8,
  },

  at: {
    fontSize: 10,
    fontFamily: "Pretendard-Medium",
    color: colors.textMuted,
  },

  stats: {
    flex: 1,
    fontSize: 11,
    fontFamily: "Pretendard-SemiBold",
    color: colors.text,
  },

  hint: {
    fontSize: 10,
    fontFamily: "Pretendard-Medium",
    color: colors.textMuted,
  },
});
