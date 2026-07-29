import { Ionicons } from "@expo/vector-icons";
import { useRouter } from "expo-router";
import { useState } from "react";
import { ScrollView, StyleSheet, Switch, TouchableOpacity, View } from "react-native";
import { useSafeAreaInsets } from "react-native-safe-area-context";

import { Text } from "@/components/text";
import { colors } from "@/constants/theme";
import { NOTIFICATION_SETTINGS } from "@/constants/notification-settings-mock";

export default function NotificationSettingsScreen() {
  const router = useRouter();
  const insets = useSafeAreaInsets();

  const [enabled, setEnabled] = useState<Record<string, boolean>>(
    Object.fromEntries(NOTIFICATION_SETTINGS.map((item) => [item.id, true])),
  );

  return (
    <ScrollView
      style={{ backgroundColor: colors.bg }}
      contentContainerStyle={[styles.screen, { paddingTop: insets.top + 16 }]}
    >
      <View style={styles.header}>
        <TouchableOpacity
          style={styles.backBtn}
          activeOpacity={0.7}
          onPress={() => router.back()}
        >
          <Ionicons name="arrow-back" size={20} color={colors.iconDark} />
        </TouchableOpacity>
        <Text style={styles.title}>알림 설정</Text>
      </View>

      <View style={styles.card}>
        {NOTIFICATION_SETTINGS.map((item, i) => (
          <View key={item.id}>
            {i > 0 && <View style={styles.divider} />}
            <View style={styles.row}>
              <View style={styles.iconChip}>
                <Ionicons name={item.icon} size={18} color={colors.white} />
              </View>

              <Text style={styles.label}>{item.label}</Text>

              <Switch
                value={enabled[item.id]}
                onValueChange={(value) =>
                  setEnabled((prev) => ({ ...prev, [item.id]: value }))
                }
                trackColor={{ false: colors.offTint, true: colors.iconDark }}
                thumbColor={colors.white}
              />
            </View>
          </View>
        ))}
      </View>
    </ScrollView>
  );
}

const styles = StyleSheet.create({
  screen: {
    paddingHorizontal: 16,
    paddingBottom: 32,
  },

  header: {
    flexDirection: "row",
    alignItems: "center",
    gap: 12,
    marginBottom: 16,
  },

  backBtn: {
    width: 40,
    height: 40,
    borderRadius: 20,
    borderWidth: 1,
    borderColor: colors.border,
    alignItems: "center",
    justifyContent: "center",
  },

  title: {
    fontSize: 20,
    fontFamily: "Pretendard-Bold",
    color: colors.text,
  },

  card: {
    backgroundColor: colors.bg,
    borderRadius: 16,
    borderWidth: 1,
    borderColor: colors.border,
    paddingHorizontal: 14,
    marginBottom: 12,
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
    flex: 1,
    fontSize: 14,
    fontFamily: "Pretendard-SemiBold",
    color: colors.iconDark,
  },
});
