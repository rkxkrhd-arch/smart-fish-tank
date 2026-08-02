import { Ionicons } from "@expo/vector-icons";
import { ActivityIndicator, StyleSheet, TouchableOpacity, View } from "react-native";

import { Text } from "@/components/text";
import { colors } from "@/constants/theme";
import { useLivestock } from "@/hooks/use-livestock";

export function TankInfoCard({ onPress }: { onPress?: () => void }) {
  const { items, loading, failed, totalCount, speciesCount } = useLivestock();

  return (
    <View style={styles.card}>
      <TouchableOpacity
        style={styles.titleRow}
        activeOpacity={0.7}
        onPress={onPress}
      >
        <Text style={styles.title}>내 어항 정보</Text>
        <Ionicons name="chevron-forward" size={16} color={colors.textMuted} />
      </TouchableOpacity>

      <View style={styles.statRow}>
        <View style={styles.statBox}>
          <Text style={styles.statValue}>{totalCount}마리</Text>
          <Text style={styles.statLabel}>총 마리수</Text>
        </View>
        <View style={styles.statBox}>
          <Text style={styles.statValue}>{speciesCount}종</Text>
          <Text style={styles.statLabel}>어종 수</Text>
        </View>
      </View>

      <Text style={styles.speciesLabel}>보유 어종</Text>

      {loading ? (
        <ActivityIndicator style={styles.state} color={colors.textMuted} />
      ) : failed ? (
        <Text style={styles.state}>어항 정보를 불러오지 못했어요</Text>
      ) : items?.length === 0 ? (
        <Text style={styles.state}>등록된 어종이 없어요</Text>
      ) : (
        <View style={styles.chipRow}>
          {items?.map((item) => (
            <View key={item.livestockId} style={styles.chip}>
              <Text style={styles.chipText}>{item.commonName}</Text>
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

  titleRow: {
    flexDirection: "row",
    justifyContent: "space-between",
    alignItems: "center",
    marginBottom: 16,
  },

  title: {
    fontSize: 16,
    fontFamily: "Pretendard-Bold",
    color: colors.aiSummaryText,
  },

  statRow: {
    flexDirection: "row",
    gap: 8,
    marginBottom: 16,
  },

  statBox: {
    flex: 1,
    backgroundColor: colors.tankStatBg,
    borderRadius: 12,
    padding: 12,
    gap: 4,
  },

  statValue: {
    fontSize: 16,
    fontFamily: "Pretendard-Bold",
    color: colors.aiSummaryText,
  },

  statLabel: {
    fontSize: 11,
    color: colors.textMuted,
  },

  speciesLabel: {
    fontSize: 12,
    fontFamily: "Pretendard-SemiBold",
    color: colors.aiSummaryText,
    marginBottom: 10,
  },

  chipRow: {
    flexDirection: "row",
    flexWrap: "wrap",
    gap: 8,
  },

  state: {
    fontSize: 12,
    fontFamily: "Pretendard-Medium",
    color: colors.textMuted,
    paddingVertical: 6,
  },

  chip: {
    backgroundColor: colors.tankThumbBg,
    borderRadius: 16,
    paddingHorizontal: 12,
    paddingVertical: 8,
  },

  chipText: {
    fontSize: 12,
    fontFamily: "Pretendard-SemiBold",
    color: colors.aiSummaryText,
  },
});
