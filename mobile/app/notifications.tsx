import { Ionicons } from "@expo/vector-icons";
import { useFocusEffect, useRouter } from "expo-router";
import { useCallback, useMemo, useState } from "react";
import {
  ActivityIndicator,
  ScrollView,
  StyleSheet,
  TouchableOpacity,
  View,
} from "react-native";
import { useSafeAreaInsets } from "react-native-safe-area-context";

import { NotificationCategoryTabs } from "@/components/notifications/category-tabs";
import { NotificationCard } from "@/components/notifications/notification-card";
import { Text } from "@/components/text";
import { colors } from "@/constants/theme";
import {
  ALERT_FILTER_TYPES,
  ALERT_TYPE_LABEL,
} from "@/constants/alert-stage";
import { Alert, getAlerts, markAlertRead } from "@/lib/api/alerts";
import { getSensorTankId, getUserId } from "@/lib/storage";

const TABS = [
  { id: "all" as const, label: "전체" },
  ...ALERT_FILTER_TYPES.map((type) => ({
    id: type,
    label: ALERT_TYPE_LABEL[type],
  })),
];

type CategoryFilter = (typeof TABS)[number]["id"];


export default function NotificationsScreen() {
  const router = useRouter();
  const insets = useSafeAreaInsets();

  const [alerts, setAlerts] = useState<Alert[] | null>(null);
  const [failed, setFailed] = useState(false);
  const [category, setCategory] = useState<CategoryFilter>("all");

  // 화면에 들어올 때마다 다시 받는다. 푸시를 탭해서 들어오는 경로가 있어
  // 목록이 오래된 채로 남으면 안 된다.
  useFocusEffect(
    useCallback(() => {
      let cancelled = false;

      (async () => {
        const [userId, tankId] = await Promise.all([
          getUserId(),
          getSensorTankId(),
        ]);

        if (userId === null || tankId === null) {
          if (!cancelled) setFailed(true);
          return;
        }

        const result = await getAlerts(userId, tankId);
        if (cancelled) return;

        if (result.ok) {
          setAlerts(result.page.content);
          setFailed(false);
        } else {
          setFailed(true);
        }
      })();

      return () => {
        cancelled = true;
      };
    }, []),
  );

  const filtered = useMemo(
    () =>
      (alerts ?? []).filter(
        (item) => category === "all" || item.type === category,
      ),
    [alerts, category],
  );

  /**
   * 읽음 처리는 서버 응답을 기다리지 않는다.
   * 화면을 먼저 바꾸고 요청을 보낸다 — 실패해도 다음 조회에서 맞춰진다.
   */
  const handlePress = async (item: Alert) => {
    if (!item.read) {
      setAlerts((prev) =>
        (prev ?? []).map((a) =>
          a.alertId === item.alertId ? { ...a, read: true } : a,
        ),
      );

      const userId = await getUserId();
      if (userId !== null) markAlertRead(userId, item.alertId);
    }

    if (item.type === "BEHAVIOR") {
      router.push(`/notifications/${item.alertId}`);
    }
  };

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
        tabs={TABS}
        active={category}
        onChange={setCategory}
      />

      {alerts === null && !failed ? (
        <ActivityIndicator style={styles.state} color={colors.textMuted} />
      ) : failed ? (
        <Text style={styles.empty}>알림을 불러오지 못했어요.</Text>
      ) : filtered.length === 0 ? (
        <Text style={styles.empty}>해당하는 알림이 없습니다.</Text>
      ) : (
        filtered.map((item) => (
          <NotificationCard
            key={item.alertId}
            item={item}
            onPress={() => handlePress(item)}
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

  state: {
    marginTop: 40,
  },

  empty: {
    textAlign: "center",
    color: colors.textMuted,
    marginTop: 40,
  },
});
