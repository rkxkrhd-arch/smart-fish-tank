import { Ionicons } from "@expo/vector-icons";
import { StyleSheet, View } from "react-native";

import { Text } from "@/components/text";
import { colors } from "@/constants/theme";

export const AI_SUMMARY_MAX_HEIGHT = 12 + 14 * 2 + 16 + 6 + 19 * 5;

export function AiSummaryCard({ text }: { text: string }) {
  return (
    <View style={styles.card}>
      <View style={styles.labelRow}>
        <Ionicons name="sparkles" size={13} color={colors.chartLine} />
        <Text style={styles.label}>AI 요약</Text>
      </View>
      <Text style={styles.body} numberOfLines={5}>
        {text}
      </Text>
    </View>
  );
}

const styles = StyleSheet.create({
  card: {
    backgroundColor: colors.aiSummaryBg,
    borderRadius: 14,
    padding: 14,
    marginTop: 12,
    gap: 6,
  },

  labelRow: {
    flexDirection: "row",
    alignItems: "center",
    gap: 4,
  },

  label: {
    fontSize: 12,
    fontFamily: "Pretendard-SemiBold",
    color: colors.chartLine,
  },

  body: {
    fontSize: 13,
    lineHeight: 19,
    color: colors.aiSummaryText,
  },
});
