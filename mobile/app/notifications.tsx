import { Ionicons } from "@expo/vector-icons";
import { useRouter } from "expo-router";
import { useMemo, useState } from "react";
import { ScrollView, StyleSheet, TouchableOpacity, View } from "react-native";
import { useSafeAreaInsets } from "react-native-safe-area-context";

import { NotificationCategoryTabs } from "@/components/notifications/category-tabs";
import { NotificationCard } from "@/components/notifications/notification-card";
import { Text } from "@/components/text";
import { colors } from "@/constants/theme";
import {
  NOTIFICATION_CATEGORIES,
  NOTIFICATION_DETAIL_CATEGORY,
  NotificationCategory,
} from "@/constants/notifications-mock";
import {
  markNotificationRead,
  useNotifications,
} from "@/store/notifications-store";

type CategoryFilter = "all" | NotificationCategory;

export default function NotificationsScreen() {
  const router = useRouter();
  const insets = useSafeAreaInsets();
  const notifications = useNotifications();

  const [category, setCategory] = useState<CategoryFilter>("all");

  const filtered = useMemo(() => {
    return notifications.filter((item) => {
      if (category !== "all" && item.category !== category) return false;
      return true;
    });
  }, [notifications, category]);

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
        <Text style={styles.title}>알림</Text>
      </View>

      <NotificationCategoryTabs<CategoryFilter>
        tabs={NOTIFICATION_CATEGORIES}
        active={category}
        onChange={setCategory}
      />

      {filtered.length === 0 ? (
        <Text style={styles.empty}>해당하는 알림이 없습니다.</Text>
      ) : (
        filtered.map((item) => (
          <NotificationCard
            key={item.id}
            item={item}
            onPress={() => {
              markNotificationRead(item.id);
              if (item.category === NOTIFICATION_DETAIL_CATEGORY) {
                router.push(`/notifications/${item.id}`);
              }
            }}
          />
        ))
      )}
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

  empty: {
    textAlign: "center",
    color: colors.textMuted,
    marginTop: 40,
  },
});
