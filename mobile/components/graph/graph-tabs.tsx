import { StyleSheet, TouchableOpacity, View } from "react-native";

import { Text } from "@/components/text";
import { colors } from "@/constants/theme";
import { MetricId } from "@/constants/graph-mock";

export function GraphTabs({
  tabs,
  active,
  onChange,
}: {
  tabs: { id: MetricId; label: string }[];
  active: MetricId;
  onChange: (id: MetricId) => void;
}) {
  return (
    <View style={styles.row}>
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
    </View>
  );
}

const styles = StyleSheet.create({
  row: {
    flexDirection: "row",
    backgroundColor: colors.offTint,
    borderRadius: 12,
    padding: 4,
    gap: 4,
    marginBottom: 16,
  },

  tab: {
    flex: 1,
    alignItems: "center",
    paddingVertical: 8,
    borderRadius: 9,
  },

  tabActive: {
    backgroundColor: colors.bg,
    shadowColor: colors.black,
    shadowOpacity: 0.06,
    shadowRadius: 4,
    shadowOffset: { width: 0, height: 1 },
    elevation: 1,
  },

  label: {
    fontSize: 13,
    fontFamily: "Pretendard-Medium",
    color: colors.textMuted,
  },

  labelActive: {
    color: colors.text,
    fontFamily: "Pretendard-SemiBold",
  },
});
