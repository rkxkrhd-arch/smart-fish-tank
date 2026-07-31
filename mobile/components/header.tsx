import { Ionicons } from "@expo/vector-icons";
import { useRouter } from "expo-router";
import { StyleSheet, TouchableOpacity, View } from "react-native";

import { Text } from "@/components/text";
import { colors } from "@/constants/theme";
import { useUnreadNotificationCount } from "@/store/notifications-store";

export function Header() {
  const router = useRouter();
  const badgeCount = useUnreadNotificationCount();

  return (
    <View style={styles.header}>
      <Text style={styles.title}>Smart Fish Tank</Text>

      <TouchableOpacity
        style={styles.bellBtn}
        activeOpacity={0.7}
        onPress={() => router.push("/notifications")}
      >
        <Ionicons name="notifications-outline" size={19} color={colors.iconDark} />
        {badgeCount > 0 && (
          <View style={styles.bellBadge}>
            <Text style={styles.bellBadgeText}>{badgeCount}</Text>
          </View>
        )}
      </TouchableOpacity>
    </View>
  );
}

const styles = StyleSheet.create({
  header: {
    flexDirection: "row",
    justifyContent: "space-between",
    alignItems: "center",
    marginBottom: 16,
  },

  title: {
    fontSize: 20,
    fontFamily: "Pretendard-Bold",
    color: colors.text,
  },

  bellBtn: {
    width: 40,
    height: 40,
    borderRadius: 20,
    borderWidth: 1,
    borderColor: colors.border,
    alignItems: "center",
    justifyContent: "center",
  },

  bellBadge: {
    position: "absolute",
    top: -4,
    right: -4,
    width: 16,
    height: 16,
    borderRadius: 8,
    backgroundColor: colors.live,
    alignItems: "center",
    justifyContent: "center",
  },

  bellBadgeText: {
    fontSize: 10,
    fontFamily: "Pretendard-Bold",
    color: colors.white,
  },
});
