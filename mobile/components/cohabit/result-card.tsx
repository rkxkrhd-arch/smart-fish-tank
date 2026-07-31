import { Ionicons } from "@expo/vector-icons";
import { StyleSheet, View } from "react-native";

import { Text } from "@/components/text";
import { StatusBadge } from "@/components/status-badge";
import { colors } from "@/constants/theme";
import { CohabitationResult } from "@/constants/cohabit-mock";

export function CohabitResultCard({
  speciesName,
  count,
  result,
}: {
  speciesName: string;
  count: number;
  result: CohabitationResult;
}) {
  return (
    <View style={styles.card}>
      <View style={styles.headerRow}>
        <View style={styles.headerText}>
          <Text style={styles.name}>
            {speciesName} {count}마리
          </Text>
          <Text style={styles.score}>궁합 점수 {result.score}점</Text>
        </View>
        <StatusBadge status={result.status} />
      </View>

      <View style={styles.summaryBox}>
        <View style={styles.summaryHeader}>
          <Ionicons
            name="sparkles-outline"
            size={13}
            color={colors.aiSummaryText}
          />
          <Text style={styles.summaryLabel}>AI 분석 요약</Text>
        </View>
        <Text style={styles.summaryText}>{result.summary}</Text>
      </View>

      <Text style={styles.sectionTitle}>기존 사육 생물과의 궁합</Text>
      <View style={styles.pairwiseList}>
        {result.pairwise.map((p, i) => (
          <View key={p.targetName}>
            {i > 0 && <View style={styles.divider} />}
            <View style={styles.pairwiseRow}>
              <StatusBadge status={p.status} />
              <View style={styles.pairwiseText}>
                <Text style={styles.pairwiseName}>{p.targetName}</Text>
                <Text style={styles.pairwiseReason}>{p.reason}</Text>
              </View>
            </View>
          </View>
        ))}
      </View>

      {result.tips.length > 0 && (
        <>
          <Text style={styles.sectionTitle}>참고 사항</Text>
          {result.tips.map((tip) => (
            <View key={tip} style={styles.tipRow}>
              <Ionicons
                name="bulb-outline"
                size={14}
                color={colors.textMuted}
              />
              <Text style={styles.tipText}>{tip}</Text>
            </View>
          ))}
        </>
      )}
    </View>
  );
}

const styles = StyleSheet.create({
  card: {
    backgroundColor: colors.bg,
    borderRadius: 16,
    borderWidth: 1,
    borderColor: colors.border,
    padding: 14,
    marginBottom: 24,
  },

  headerRow: {
    flexDirection: "row",
    justifyContent: "space-between",
    alignItems: "flex-start",
    marginBottom: 14,
  },

  headerText: {
    gap: 2,
  },

  name: {
    fontSize: 16,
    fontFamily: "Pretendard-Bold",
    color: colors.aiSummaryText,
  },

  score: {
    fontSize: 12,
    color: colors.textMuted,
  },

  summaryBox: {
    backgroundColor: colors.aiSummaryBg,
    borderRadius: 12,
    padding: 12,
    marginBottom: 16,
    gap: 6,
  },

  summaryHeader: {
    flexDirection: "row",
    alignItems: "center",
    gap: 6,
  },

  summaryLabel: {
    fontSize: 11,
    fontFamily: "Pretendard-SemiBold",
    color: colors.aiSummaryText,
  },

  summaryText: {
    fontSize: 13,
    lineHeight: 19,
    color: colors.aiSummaryText,
  },

  sectionTitle: {
    fontSize: 12,
    fontFamily: "Pretendard-SemiBold",
    color: colors.textMuted,
    marginBottom: 8,
  },

  pairwiseList: {
    backgroundColor: colors.tankStatBg,
    borderRadius: 12,
    paddingHorizontal: 12,
    marginBottom: 16,
  },

  pairwiseRow: {
    flexDirection: "row",
    alignItems: "flex-start",
    gap: 10,
    paddingVertical: 12,
  },

  pairwiseText: {
    flex: 1,
    gap: 2,
  },

  divider: {
    height: 1,
    backgroundColor: colors.border,
  },

  pairwiseName: {
    fontSize: 13,
    fontFamily: "Pretendard-SemiBold",
    color: colors.aiSummaryText,
  },

  pairwiseReason: {
    fontSize: 12,
    lineHeight: 17,
    color: colors.textMuted,
  },

  tipRow: {
    flexDirection: "row",
    alignItems: "flex-start",
    gap: 8,
    marginBottom: 8,
  },

  tipText: {
    flex: 1,
    fontSize: 12,
    lineHeight: 17,
    color: colors.textMuted,
  },
});
