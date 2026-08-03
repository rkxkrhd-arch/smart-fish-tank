import { ScrollView, StyleSheet, TouchableOpacity } from "react-native";

import { Text } from "@/components/text";
import { colors } from "@/constants/theme";

export function NotificationCategoryTabs<T extends string>({
  tabs,
  active,
  onChange,
}: {
  tabs: { id: T; label: string }[];
  active: T;
  onChange: (id: T) => void;
}) {
  return (
    <ScrollView
      horizontal
      showsHorizontalScrollIndicator={false}
      // 🔴 세로 flex 컨테이너 안에 놓이면 ScrollView 가 남는 높이를 전부 가져간다.
      //    그러면 탭 알약이 화면 끝까지 늘어난다. 내용 높이만 쓰도록 못박는다.
      style={styles.scroll}
      contentContainerStyle={styles.row}
    >
      {tabs.map((tab) => {
        const focused = tab.id === active;
        return (
          <TouchableOpacity
            key={tab.id}
            style={[styles.tab, focused && styles.tabActive]}
            onPress={() => onChange(tab.id)}
            activeOpacity={0.7}
          >
            <Text style={[styles.label, focused && styles.labelActive]}>
              {tab.label}
            </Text>
          </TouchableOpacity>
        );
      })}
    </ScrollView>
  );
}

const styles = StyleSheet.create({
  scroll: {
    flexGrow: 0,
  },

  row: {
    flexDirection: "row",
    // 가로 배치라 교차축이 세로다. 기본값 stretch 로 두면 알약이
    // 줄 높이에 맞춰 늘어난다.
    alignItems: "center",
    gap: 8,
    paddingBottom: 12,
  },

  tab: {
    paddingHorizontal: 14,
    paddingVertical: 7,
    borderRadius: 16,
    backgroundColor: colors.offTint,
  },

  tabActive: {
    backgroundColor: colors.iconDark,
  },

  label: {
    fontSize: 12,
    fontFamily: "Pretendard-SemiBold",
    color: colors.iconDark,
  },

  labelActive: {
    color: colors.white,
  },
});
