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
  row: {
    flexDirection: "row",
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
