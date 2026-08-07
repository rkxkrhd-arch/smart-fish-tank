import { StyleSheet, View } from "react-native";

import { Text } from "@/components/text";
import { colors } from "@/constants/theme";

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

/**
 * 🔴 이 값들은 **언제나 지난 24시간**이다 — 위의 시간/일 토글과 무관하다
 * (`GraphSummary` 주석: 서버가 interval 을 무시하고 24시간으로 준다).
 *
 * <p>그래서 기간을 글로 적어 둔다. 안 적으면 일 단위로 보는 사용자가 이 "최고" 를
 * **화면에 그려진 9일치의 최고**로 읽는다 — 실제로는 어제오늘 값이라 그래프와 숫자가
 * 안 맞는 것처럼 보인다. 토글을 움직여도 이 숫자만 안 변하는 것이 그 증거인데,
 * 그건 사용자가 알아채라고 둘 단서가 아니다.
 */
const PERIOD_CAPTION = "최근 24시간";

export function StatSummaryBar({ items }: { items: StatItem[] }) {
  return (
    <View style={styles.box}>
      {/* 테두리 위에 걸터앉아 선을 끊는다 — 기간이 이 상자 전체에 걸린다는 뜻이 모양으로 읽힌다.
          배경색이 화면과 같아야 선이 실제로 끊겨 보인다. */}
      <Text style={styles.caption}>{PERIOD_CAPTION}</Text>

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
  // 채우지 않고 테두리만 쓴다. 차트에서 테두리를 걷어낸 만큼, 이 상자가 화면에서
  // 유일한 테두리가 되어 "여기까지가 한 묶음" 이라는 경계 역할을 혼자 한다.
  box: {
    borderWidth: 1,
    borderColor: colors.border,
    borderRadius: 14,
    paddingTop: 16,
    paddingBottom: 14,
    marginTop: 22,
  },

  caption: {
    position: "absolute",
    top: -7,
    alignSelf: "center",
    paddingHorizontal: 8,
    backgroundColor: colors.bg,

    fontSize: 11,
    fontFamily: "Pretendard-Medium",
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
