import { StyleSheet, View } from "react-native";

import { Text } from "@/components/text";
import { colors } from "@/constants/theme";
import { CURRENT_LIVESTOCK } from "@/constants/cohabit-mock";

export function LivestockSummaryCard() {
  const totalCount = CURRENT_LIVESTOCK.reduce((sum, l) => sum + l.count, 0);

  return (
    <View style={styles.card}>
      <Text style={styles.title}>내 어항 현황</Text>
      <Text style={styles.subtitle}>
        총 {totalCount}마리 · {CURRENT_LIVESTOCK.length}종 사육 중
      </Text>

      <View style={styles.list}>
        {CURRENT_LIVESTOCK.map((l, i) => (
          <View key={l.id}>
            {i > 0 && <View style={styles.divider} />}
            <View style={styles.row}>
              <Text style={styles.name}>{l.name}</Text>
              <Text style={styles.count}>{l.count}마리</Text>
            </View>
          </View>
        ))}
      </View>
    </View>
  );
}

const styles = StyleSheet.create({
  card: {
    backgroundColor: colors.bg,
    borderRadius: 16,
    borderWidth: 1,
    borderColor: colors.border,
    padding: 14,
    marginBottom: 12,
  },

  title: {
    fontSize: 16,
    fontFamily: "Pretendard-Bold",
    color: colors.aiSummaryText,
    marginBottom: 4,
  },

  subtitle: {
    fontSize: 12,
    color: colors.textMuted,
    marginBottom: 12,
  },

  list: {
    backgroundColor: colors.tankStatBg,
    borderRadius: 12,
    paddingHorizontal: 12,
  },

  row: {
    flexDirection: "row",
    justifyContent: "space-between",
    alignItems: "center",
    paddingVertical: 10,
  },

  divider: {
    height: 1,
    backgroundColor: colors.border,
  },

  name: {
    fontSize: 13,
    fontFamily: "Pretendard-SemiBold",
    color: colors.aiSummaryText,
  },

  count: {
    fontSize: 13,
    color: colors.textMuted,
  },
});
