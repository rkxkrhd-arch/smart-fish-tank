import { Ionicons } from "@expo/vector-icons";
import { StyleSheet, View } from "react-native";

import { StatusBadge } from "@/components/status-badge";
import { Text } from "@/components/text";
import { AlertStage } from "@/constants/alert-stage";
import { colors } from "@/constants/theme";

export type WaterParam = {
  id: string;
  label: string;
  value: string;
  unit: string;
  stage: AlertStage;
  icon: keyof typeof Ionicons.glyphMap;
  iconBg: string;
  iconColor: string;
};

export function WaterCard({ item }: { item: WaterParam }) {
  return (
    <View style={styles.card}>
      <View style={styles.top}>
        <View style={[styles.iconChip, { backgroundColor: item.iconBg }]}>
          <Ionicons name={item.icon} size={16} color={item.iconColor} />
        </View>

        <StatusBadge stage={item.stage} />
      </View>

      <Text style={styles.label}>{item.label}</Text>

      <View style={styles.valueRow}>
        <Text style={styles.value}>{item.value}</Text>
        {!!item.unit && <Text style={styles.unit}>{item.unit}</Text>}
      </View>
    </View>
  );
}

const styles = StyleSheet.create({
  card: {
    flexGrow: 1,
    flexBasis: "47%",
    backgroundColor: colors.bg,
    borderRadius: 16,
    borderWidth: 1,
    borderColor: colors.border,
    padding: 14,
  },

  top: {
    flexDirection: "row",
    justifyContent: "space-between",
    alignItems: "center",
    marginBottom: 12,
  },

  iconChip: {
    width: 28,
    height: 28,
    borderRadius: 8,
    alignItems: "center",
    justifyContent: "center",
  },

  label: {
    fontSize: 12,
    color: colors.textMuted,
    marginBottom: 2,
  },

  valueRow: {
    flexDirection: "row",
    alignItems: "baseline",
    gap: 3,
  },

  value: {
    fontSize: 20,
    fontFamily: "Pretendard-Bold",
    color: colors.text,
  },

  unit: {
    fontSize: 11,
    color: colors.textMuted,
  },
});
