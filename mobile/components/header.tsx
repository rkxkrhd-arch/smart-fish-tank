import { Ionicons } from "@expo/vector-icons";
import { useRouter } from "expo-router";
import { StyleSheet, TouchableOpacity, View } from "react-native";

import { Text } from "@/components/text";
import { colors } from "@/constants/theme";
import { useUnreadCount } from "@/hooks/use-unread-count";

export function Header() {
  const router = useRouter();
  const badgeCount = useUnreadCount();

  return (
    <View style={styles.header}>
      <Text style={styles.title}>Smart Fish Tank</Text>

      <TouchableOpacity
        style={styles.bellBtn}
        activeOpacity={0.7}
        hitSlop={10}
        onPress={() => router.push("/notifications")}
      >
        {/* 배지는 아이콘 자체에 붙어야 한다. 터치 영역은 hitSlop 으로 넓히고
            래퍼는 아이콘 크기에 딱 맞춰 배지가 멀어지지 않게 한다. */}
        <View style={styles.bellIconWrap}>
          <Ionicons name="notifications-outline" size={22} color={colors.iconDark} />
          {badgeCount > 0 && (
            <View style={styles.bellBadge}>
              {/* 세 자리부터는 배지를 벗어난다. 정확한 숫자보다 "많다"가 중요한 자리다. */}
              <Text style={styles.bellBadgeText}>
                {badgeCount > 99 ? "99+" : badgeCount}
              </Text>
            </View>
          )}
        </View>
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
    alignItems: "center",
    justifyContent: "center",
  },

  bellIconWrap: {
    position: "relative",
  },

  // width 고정이 아니라 minWidth + 좌우 여백이다. 한 자리는 지금과 같은 원이고
  // 두 자리·"99+" 는 가로로 늘어난 알약이 된다 — 고정 폭이면 글자가 잘린다.
  bellBadge: {
    position: "absolute",
    top: -3,
    right: -5,
    minWidth: 15,
    height: 15,
    borderRadius: 7.5,
    paddingHorizontal: 3,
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
