import { Ionicons } from "@expo/vector-icons";
import { useFocusEffect, useRouter } from "expo-router";
import { useCallback, useEffect, useState } from "react";
import {
  ActivityIndicator,
  Alert,
  Linking,
  ScrollView,
  StyleSheet,
  Switch,
  TouchableOpacity,
  View,
} from "react-native";
import { useSafeAreaInsets } from "react-native-safe-area-context";

import { Text } from "@/components/text";
import { colors } from "@/constants/theme";
import { NOTIFICATION_SETTINGS } from "@/constants/notification-settings";
import {
  getNotificationSettings,
  NotificationSettings,
  updateNotificationSettings,
} from "@/lib/api/notification-settings";
import { syncNotificationSettingsWithPermission } from "@/lib/notification-sync";
import { getPermission } from "@/lib/push";
import { getUserId } from "@/lib/storage";

export default function NotificationSettingsScreen() {
  const router = useRouter();
  const insets = useSafeAreaInsets();

  // 서버에서 받기 전에는 null. 받은 뒤에만 토글을 조작할 수 있다.
  const [enabled, setEnabled] = useState<NotificationSettings | null>(null);
  const [saving, setSaving] = useState(false);

  useEffect(() => {
    let cancelled = false;

    (async () => {
      const userId = await getUserId();
      if (userId === null) return;

      const result = await getNotificationSettings(userId);
      if (!cancelled && result.ok) setEnabled(result.settings);
    })();

    return () => {
      cancelled = true;
    };
  }, []);

  /**
   * 토글 하나를 바꾸고 서버에 저장한다.
   *
   * 화면을 먼저 바꾸고(낙관적 갱신) 실패하면 되돌린다.
   * 서버 응답을 기다렸다 바꾸면 토글이 굼떠 보인다.
   *
   * 서버가 일곱 개를 전부 요구하므로 바뀐 하나만 보내지 않는다.
   */
  const toggle = async (id: keyof NotificationSettings, value: boolean) => {
    if (!enabled || saving) return;

    const before = enabled;
    const next = { ...enabled, [id]: value };

    setEnabled(next);
    setSaving(true);

    const userId = await getUserId();
    const ok = userId !== null && (await updateNotificationSettings(userId, next));

    setSaving(false);

    if (!ok) {
      setEnabled(before);
      Alert.alert("저장에 실패했어요", "네트워크 상태를 확인하고 다시 시도해주세요.");
    }
  };

  // OS 권한이 꺼져 있으면 토글이 아무 의미가 없다. 다 켜도 알림이 안 온다.
  const [allowed, setAllowed] = useState(true);

  // 화면에 들어올 때마다 확인한다. 사용자가 기기 설정에서 켜고 돌아올 수 있어서다.
  // requestPermission이 아니라 getPermission을 쓴다 — 여기서 팝업이 뜨면 안 된다.
  //
  // 🔴 권한 확인 뒤 서버 설정을 맞춘다. 기기 설정을 다녀오는 경로가 바로 이 화면이라,
  //    여기서 안 맞추면 홈으로 나갔다 들어와야 반영된다.
  //    바뀐 값이 있으면 화면도 같이 갱신한다 — 안 그러면 토글이 옛 값을 보여준다.
  useFocusEffect(
    useCallback(() => {
      let cancelled = false;

      (async () => {
        const permission = await getPermission();
        if (cancelled) return;
        setAllowed(permission === "granted");

        const synced = await syncNotificationSettingsWithPermission(permission);
        if (!cancelled && synced !== null) setEnabled(synced);
      })();

      return () => {
        cancelled = true;
      };
    }, []),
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

      {!allowed && (
        <View style={styles.banner}>
          <Ionicons
            name="notifications-off-outline"
            size={20}
            color={BANNER_ACCENT}
          />
          <View style={styles.bannerBody}>
            <Text style={styles.bannerTitle}>알림이 꺼져 있어요</Text>
            <Text style={styles.bannerText}>
              기기 설정에서 알림을 허용해야 아래 항목을 받을 수 있어요.
            </Text>
          </View>
          <TouchableOpacity
            style={styles.bannerBtn}
            activeOpacity={0.7}
            onPress={() => Linking.openSettings()}
          >
            <Text style={styles.bannerBtnText}>설정 열기</Text>
          </TouchableOpacity>
        </View>
      )}

      {enabled === null ? (
        <ActivityIndicator style={styles.loading} color={colors.textMuted} />
      ) : (
      <View style={styles.card}>
        {NOTIFICATION_SETTINGS.map((item, i) => {
          // 스위치가 꺼져 보이는 조건과 **같은 식**을 쓴다. 따로 계산하면 스위치는
          // 꺼져 있는데 아이콘만 켜진 색으로 남는 조합이 생긴다.
          const on = allowed && enabled[item.id];

          return (
            <View key={item.id}>
              {i > 0 && <View style={styles.divider} />}
              {/* 🔴 흐림(`rowDisabled`)은 **권한이 없을 때만**이다. 항목별 꺼짐과 뜻이 다르다 —
                  꺼짐은 사용자가 정한 값이고, 권한 없음은 켜도 알림이 오지 않는 상태다.
                  꺼진 줄까지 흐리게 하면 그 구분이 사라진다. */}
              <View style={[styles.row, !allowed && styles.rowDisabled]}>
                {/* 꺼진 줄은 아이콘 칩·글자까지 회색으로 내린다 — 수동 제어의 자동제어 줄
                    (`components/manual-control/auto-control-block.tsx`)과 같은 규칙이다.
                    스위치만 회색이면 줄 전체를 훑을 때 꺼진 줄도 켜져 보인다. */}
                <View
                  style={[
                    styles.iconChip,
                    { backgroundColor: on ? colors.menuIconBg : colors.offTint },
                  ]}
                >
                  <Ionicons
                    name={item.icon}
                    size={18}
                    color={on ? colors.white : colors.offIcon}
                  />
                </View>

                <Text
                  style={[
                    styles.label,
                    { color: on ? colors.iconDark : colors.offIcon },
                  ]}
                >
                  {item.label}
                </Text>

                <Switch
                  value={on}
                  onValueChange={(value) => toggle(item.id, value)}
                  disabled={!allowed || saving}
                  trackColor={{ false: colors.offTint, true: colors.iconDark }}
                  thumbColor={colors.white}
                />
              </View>
            </View>
          );
        })}
      </View>
      )}
    </ScrollView>
  );
}

// 권한 안내 배너 색. 알림 단계의 "주의"와 같은 계열로 맞춘다.
const BANNER_TINT = "#fff0db";
const BANNER_ACCENT = "#a2610d";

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

  banner: {
    flexDirection: "row",
    alignItems: "center",
    gap: 10,
    backgroundColor: BANNER_TINT,
    borderRadius: 14,
    paddingHorizontal: 14,
    paddingVertical: 14,
    marginBottom: 12,
  },

  bannerBody: {
    flex: 1,
    gap: 2,
  },

  bannerTitle: {
    fontSize: 14,
    fontFamily: "Pretendard-Bold",
    color: BANNER_ACCENT,
  },

  bannerText: {
    fontSize: 12,
    fontFamily: "Pretendard-Medium",
    color: BANNER_ACCENT,
  },

  bannerBtn: {
    backgroundColor: BANNER_ACCENT,
    borderRadius: 10,
    paddingHorizontal: 12,
    paddingVertical: 8,
  },

  bannerBtnText: {
    fontSize: 12,
    fontFamily: "Pretendard-Bold",
    color: colors.white,
  },

  row: {
    flexDirection: "row",
    alignItems: "center",
    gap: 12,
    paddingVertical: 16,
  },

  rowDisabled: {
    opacity: 0.45,
  },

  loading: {
    paddingVertical: 32,
  },

  divider: {
    height: 1,
    backgroundColor: colors.border,
  },

  iconChip: {
    width: 36,
    height: 36,
    borderRadius: 10,
    // 배경·글자색은 켜짐/꺼짐에 따라 인라인으로 덮는다.
    alignItems: "center",
    justifyContent: "center",
  },

  label: {
    flex: 1,
    fontSize: 14,
    fontFamily: "Pretendard-Bold",
  },
});
