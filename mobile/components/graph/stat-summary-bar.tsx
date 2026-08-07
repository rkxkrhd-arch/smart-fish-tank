import { Ionicons } from "@expo/vector-icons";
import { Pressable, StyleSheet, View } from "react-native";

import { Text } from "@/components/text";
import { colors } from "@/constants/theme";

/**
 * 그래프 아래 값 바.
 *
 * ## 🔴 상단의 값 줄(`PointDetailBar`)을 여기로 합쳤다
 *
 * 예전에는 x축을 눌렀을 때 뜨는 값이 **차트 카드 맨 위**에 따로 있었다(S15P11E205-276).
 * 그 26dp 띠가 세 가지를 한꺼번에 망가뜨렸다.
 *
 * 1. 제목("최근 수온 추이")과 그래프 사이를 벌려서, 카드 위쪽에 빈 띠가 있는 것처럼 보였다.
 * 2. 이 바와 **같은 숫자를 두 번** 보여줬다 — 최고·평균·최저. 기간만 달랐다
 *    (그 칸 vs 지난 24시간). 화면에 같은 말이 두 군데 있으면 어느 쪽이 지금 값인지
 *    매번 다시 읽어야 한다.
 * 3. 값을 고르는 자리는 x축 라벨이라 **화면 아래쪽**인데, 결과는 위쪽에 떴다.
 *
 * 지금은 기간만 바뀐다. 아무것도 안 눌렀으면 "최근 24시간", 칸을 누르면 그 칸의 시각이
 * 캡션에 뜨고 아래 숫자가 그 칸의 값으로 바뀐다. 누른 자리 바로 아래에서 답이 나온다.
 *
 * ## 자리를 항상 차지한다
 *
 * 고른 것이 없어도 캡션 줄을 비워 두지 않는다. 눌렀을 때 줄이 생기면 그만큼 위의 차트가
 * 줄어들어 **그래프가 발밑에서 움찔한다** — 방금 누른 지점이 손가락 아래에서 옮겨간다.
 */
export type StatItem = { label: string; value: string; valueColor?: string };

function Stat({ label, value, valueColor }: StatItem) {
  return (
    <View style={styles.stat}>
      <Text style={styles.label} numberOfLines={1}>
        {label}
      </Text>
      <Text
        style={[styles.value, valueColor ? { color: valueColor } : null]}
        numberOfLines={1}
      >
        {value}
      </Text>
    </View>
  );
}

export function StatSummaryBar({
  caption,
  hint,
  items,
  onClear,
}: {
  /** 아래 숫자가 **언제** 값인지. "최근 24시간" 또는 고른 칸의 시각 */
  caption: string;
  /** 고른 것이 없을 때 오른쪽에 놓을 안내. 누를 수 있다는 걸 알려주는 유일한 글이다 */
  hint?: string;
  items: StatItem[];
  /**
   * 고른 칸을 푸는 버튼. 넘기면 캡션 오른쪽에 뜬다.
   *
   * 🔴 없으면 한 번 누른 뒤 **24시간 값으로 돌아갈 방법이 탭 전환뿐이다.** x축 라벨을
   *    다시 눌러도 풀리게 해 뒀지만(`graph.tsx`), 그건 화면에 안 적혀 있어 아무도 모른다.
   */
  onClear?: () => void;
}) {
  return (
    <View style={styles.card}>
      <View style={styles.captionRow}>
        <Text style={styles.caption} numberOfLines={1}>
          {caption}
        </Text>

        <View style={{ flex: 1 }} />

        {onClear ? (
          <Pressable
            onPress={onClear}
            hitSlop={10}
            style={styles.clear}
            accessibilityRole="button"
            accessibilityLabel="24시간 값으로 돌아가기"
          >
            <Ionicons name="close" size={12} color={colors.textMuted} />
            <Text style={styles.clearText}>24시간</Text>
          </Pressable>
        ) : hint ? (
          <Text style={styles.hint} numberOfLines={1}>
            {hint}
          </Text>
        ) : null}
      </View>

      <View style={styles.row}>
        {items.map((item, i) => (
          <View key={item.label} style={styles.statWrap}>
            {i > 0 && <View style={styles.divider} />}
            <Stat {...item} />
          </View>
        ))}
      </View>
    </View>
  );
}

const styles = StyleSheet.create({
  card: {
    backgroundColor: colors.offTint,
    borderRadius: 14,
    paddingTop: 10,
    paddingBottom: 12,
    paddingHorizontal: 12,
    gap: 8,

    // 차트 카드에 바짝 붙인다. 이 바가 곧 차트에서 고른 값을 받는 자리라,
    // 사이가 벌어지면 두 개의 따로 노는 블록으로 읽힌다.
    marginTop: 8,
  },

  captionRow: {
    flexDirection: "row",
    alignItems: "center",
  },

  caption: {
    fontSize: 11,
    fontFamily: "Pretendard-Bold",
    color: colors.textMuted,
  },

  hint: {
    fontSize: 10,
    fontFamily: "Pretendard-Medium",
    color: colors.textFaint,
  },

  clear: {
    flexDirection: "row",
    alignItems: "center",
    gap: 2,
  },

  clearText: {
    fontSize: 10,
    fontFamily: "Pretendard-SemiBold",
    color: colors.textMuted,
  },

  row: {
    flexDirection: "row",
  },

  statWrap: {
    flex: 1,
    flexDirection: "row",
  },

  stat: {
    flex: 1,
    alignItems: "center",
    gap: 4,
  },

  divider: {
    width: 1,
    backgroundColor: colors.border,
  },

  // 라벨도 검정 볼드다. 값과 위계는 글자 크기(11 vs 15)로만 준다 —
  // 회색으로 흐려 놓으면 무엇의 값인지 읽는 데 시간이 걸린다.
  label: {
    fontSize: 11,
    fontFamily: "Pretendard-Bold",
    color: colors.text,
  },

  value: {
    fontSize: 15,
    fontFamily: "Pretendard-Bold",
    color: colors.text,
  },
});
