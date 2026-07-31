import { StyleSheet, TouchableOpacity, View } from "react-native";

import { Text } from "@/components/text";
import { colors } from "@/constants/theme";
import { RangeId } from "@/constants/graph-mock";

const OPTIONS: { id: RangeId; label: string }[] = [
  { id: "hour", label: "시간" },
  { id: "day", label: "일" },
];

export function RangeToggle({
  value,
  onChange,
}: {
  value: RangeId;
  onChange: (id: RangeId) => void;
}) {
  return (
    <View style={styles.row}>
      {OPTIONS.map((opt) => {
        const focused = opt.id === value;
        return (
          <TouchableOpacity
            key={opt.id}
            style={[styles.pill, focused && styles.pillActive]}
            onPress={() => onChange(opt.id)}
            activeOpacity={0.7}
          >
            <Text style={[styles.label, focused && styles.labelActive]}>
              {opt.label}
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
    gap: 6,
  },

  pill: {
    paddingHorizontal: 12,
    paddingVertical: 5,
    borderRadius: 8,
    borderWidth: 1,
    borderColor: colors.border,
  },

  pillActive: {
    backgroundColor: colors.text,
    borderColor: colors.text,
  },

  label: {
    fontSize: 12,
    fontFamily: "Pretendard-Medium",
    color: colors.textMuted,
  },

  labelActive: {
    color: colors.white,
  },
});
