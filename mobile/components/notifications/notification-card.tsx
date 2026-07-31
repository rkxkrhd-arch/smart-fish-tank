import { Ionicons } from "@expo/vector-icons";
import { StyleSheet, TouchableOpacity, View } from "react-native";

import { Text } from "@/components/text";
import { colors } from "@/constants/theme";
import {
  NOTIFICATION_CATEGORY_ICON,
  NOTIFICATION_DETAIL_CATEGORY,
  NotificationItem,
} from "@/constants/notifications-mock";

export function NotificationCard({
  item,
  onPress,
}: {
  item: NotificationItem;
  onPress: () => void;
}) {
  const navigable = item.category === NOTIFICATION_DETAIL_CATEGORY;
  const borderColor = item.read ? colors.border : colors.menuIconBg;
  const chipColor = item.read ? colors.textMuted : colors.menuIconBg;
  const titleColor = item.read ? colors.textMuted : colors.iconDark;

  return (
    <TouchableOpacity
      style={[styles.card, { borderColor }]}
      activeOpacity={0.7}
      onPress={onPress}
    >
      <View style={[styles.iconChip, { backgroundColor: chipColor }]}>
        <Ionicons
          name={NOTIFICATION_CATEGORY_ICON[item.category]}
          size={18}
          color={colors.white}
        />
      </View>

      <View style={styles.body}>
        <Text style={[styles.title, { color: titleColor }]} numberOfLines={2}>
          {item.title}
        </Text>
        <Text style={styles.time}>{item.time}</Text>
      </View>

      {navigable && (
        <Ionicons
          name="chevron-forward"
          size={18}
          color={colors.textMuted}
        />
      )}
    </TouchableOpacity>
  );
}

const styles = StyleSheet.create({
  card: {
    flexDirection: "row",
    alignItems: "center",
    gap: 12,
    borderWidth: 1.5,
    borderRadius: 16,
    padding: 12,
    marginBottom: 10,
    backgroundColor: colors.bg,
  },

  iconChip: {
    width: 36,
    height: 36,
    borderRadius: 12,
    alignItems: "center",
    justifyContent: "center",
  },

  body: {
    flex: 1,
    gap: 4,
  },

  title: {
    fontSize: 13,
    fontFamily: "Pretendard-SemiBold",
  },

  time: {
    fontSize: 10,
    color: colors.textMuted,
  },
});
