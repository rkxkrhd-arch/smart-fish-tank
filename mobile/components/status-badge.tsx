import { StyleSheet, View } from "react-native";

import { Text } from "@/components/text";
import { AlertStage, ALERT_STAGE_STYLE } from "@/constants/alert-stage";

export function StatusBadge({ stage }: { stage: AlertStage }) {
  const cfg = ALERT_STAGE_STYLE[stage];

  return (
    <View style={[styles.badge, { backgroundColor: cfg.tint }]}>
      <Text style={[styles.text, { color: cfg.accent }]}>{cfg.label}</Text>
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
