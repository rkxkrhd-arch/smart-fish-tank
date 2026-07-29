import { Ionicons } from "@expo/vector-icons";
import { StyleSheet, TouchableOpacity, View } from "react-native";

import { Text } from "@/components/text";
import { colors } from "@/constants/theme";
import { SPECIES_CHIPS, TANK_STATS } from "@/constants/more-mock";

export function TankInfoCard({ onPress }: { onPress?: () => void }) {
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
        {TANK_STATS.map((stat) => (
          <View key={stat.label} style={styles.statBox}>
            <Text style={styles.statValue}>{stat.value}</Text>
            <Text style={styles.statLabel}>{stat.label}</Text>
          </View>
        ))}
      </View>

      <Text style={styles.speciesLabel}>보유 어종</Text>
      <View style={styles.chipRow}>
        {SPECIES_CHIPS.map((name) => (
          <View key={name} style={styles.chip}>
            <Text style={styles.chipText}>{name}</Text>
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
