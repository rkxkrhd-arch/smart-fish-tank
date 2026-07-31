import { StyleSheet, View } from "react-native";

import { Text } from "@/components/text";
import { STATUS_STYLE, Status } from "@/constants/theme";

export function StatusBadge({ status }: { status: Status }) {
  const cfg = STATUS_STYLE[status];

  return (
    <View style={[styles.badge, { backgroundColor: cfg.badgeBg }]}>
      <Text style={[styles.text, { color: cfg.badgeText }]}>{cfg.label}</Text>
    </View>
  );
}

const styles = StyleSheet.create({
  badge: {
    borderRadius: 12,
    paddingHorizontal: 8,
    paddingVertical: 3,
  },

  text: {
    fontSize: 10,
    fontFamily: "Pretendard-SemiBold",
  },
});
