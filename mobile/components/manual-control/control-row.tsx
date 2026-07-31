import { Ionicons } from "@expo/vector-icons";
import { ReactNode } from "react";
import { StyleSheet, View } from "react-native";

import { Text } from "@/components/text";
import { colors } from "@/constants/theme";

export function ControlRow({
  icon,
  label,
  children,
}: {
  icon: keyof typeof Ionicons.glyphMap;
  label: string;
  children: ReactNode;
}) {
  return (
    <View style={styles.row}>
      <View style={styles.iconChip}>
        <Ionicons name={icon} size={18} color={colors.white} />
      </View>

      <Text style={styles.label}>{label}</Text>

      {children}
    </View>
  );
}

const styles = StyleSheet.create({
  row: {
    flexDirection: "row",
    alignItems: "center",
    gap: 12,
    paddingVertical: 16,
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
    flex: 1,
    fontSize: 14,
    fontFamily: "Pretendard-SemiBold",
    color: colors.iconDark,
  },
});
