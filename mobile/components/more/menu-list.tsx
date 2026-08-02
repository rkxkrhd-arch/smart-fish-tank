import { Ionicons } from "@expo/vector-icons";
import { StyleSheet, TouchableOpacity, View } from "react-native";

import { Text } from "@/components/text";
import { colors } from "@/constants/theme";
import { MORE_MENU } from "@/constants/more-menu";

export function MenuList({
  onPress,
}: {
  onPress?: (id: string) => void;
}) {
  return (
    <View style={styles.card}>
      {MORE_MENU.map((item, i) => (
        <View key={item.id}>
          {i > 0 && <View style={styles.divider} />}
          <TouchableOpacity
            style={styles.row}
            activeOpacity={0.7}
            onPress={() => onPress?.(item.id)}
          >
            <View style={styles.iconChip}>
              <Ionicons name={item.icon} size={18} color={colors.white} />
            </View>
            <Text style={styles.label}>{item.label}</Text>
            <Ionicons
              name="chevron-forward"
              size={16}
              color={colors.textMuted}
            />
          </TouchableOpacity>
        </View>
      ))}
    </View>
  );
}

const styles = StyleSheet.create({
  card: {
    backgroundColor: colors.bg,
    borderRadius: 16,
    borderWidth: 1,
    borderColor: colors.border,
    paddingHorizontal: 14,
  },

  row: {
    flexDirection: "row",
    alignItems: "center",
    gap: 12,
    paddingVertical: 16,
  },

  divider: {
    height: 1,
    backgroundColor: colors.border,
  },

  iconChip: {
    width: 36,
    height: 36,
    borderRadius: 10,
    backgroundColor: colors.menuIconBg,
    alignItems: "center",
    justifyContent: "center",
  },

  label: {
    fontSize: 14,
    fontFamily: "Pretendard-SemiBold",
    color: colors.aiSummaryText,
    flex: 1,
  },
});
