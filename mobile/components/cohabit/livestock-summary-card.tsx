import { ActivityIndicator, StyleSheet, View } from "react-native";

import { Text } from "@/components/text";
import { colors } from "@/constants/theme";
import { useLivestock } from "@/hooks/use-livestock";

export function LivestockSummaryCard() {
  const { items, loading, failed, totalCount, speciesCount } = useLivestock();

  return (
    <View style={styles.card}>
      <Text style={styles.title}>내 어항 현황</Text>
      <Text style={styles.subtitle}>
        총 {totalCount}마리 · {speciesCount}종 사육 중
      </Text>

      {loading ? (
        <ActivityIndicator style={styles.state} color={colors.textMuted} />
      ) : failed ? (
        <Text style={styles.state}>어항 정보를 불러오지 못했어요</Text>
      ) : items?.length === 0 ? (
        <Text style={styles.state}>등록된 어종이 없어요</Text>
      ) : (
        <View style={styles.list}>
          {items?.map((item, i) => (
            <View key={item.livestockId}>
              {i > 0 && <View style={styles.divider} />}
              <View style={styles.row}>
                <Text style={styles.name}>{item.commonName}</Text>
                <Text style={styles.count}>{item.quantity}마리</Text>
              </View>
            </View>
          ))}
        </View>
      )}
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

  state: {
    fontSize: 12,
    fontFamily: "Pretendard-Medium",
    color: colors.textMuted,
    paddingVertical: 12,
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
