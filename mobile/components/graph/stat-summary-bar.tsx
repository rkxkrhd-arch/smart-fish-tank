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

export function StatSummaryBar({ items }: { items: StatItem[] }) {
  return (
    <View style={styles.row}>
      {items.map((item, i) => (
        <View key={item.label} style={styles.statWrap}>
          {i > 0 && <View style={styles.divider} />}
          <Stat {...item} />
        </View>
      ))}
    </View>
  );
}

const styles = StyleSheet.create({
  row: {
    flexDirection: "row",
    backgroundColor: colors.offTint,
    borderRadius: 14,
    paddingVertical: 14,
    marginTop: 16,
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
