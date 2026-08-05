import { Ionicons } from "@expo/vector-icons";
import { StyleSheet, View } from "react-native";

import { Text } from "@/components/text";
import { StatusBadge } from "@/components/status-badge";
import { colors } from "@/constants/theme";
import { CohabitationResult } from "@/lib/api/cohabitation";
import {
  AiExplanation,
  ExplanationState,
} from "@/components/cohabit/ai-explanation";

export function CohabitResultCard({
  speciesName,
  count,
  result,
  explanation,
}: {
  speciesName: string;
  count: number;
  result: CohabitationResult;
  /** 판정과 **다른 요청**으로 따로 도착한다. 판정이 먼저 그려지고 이 칸만 나중에 채워진다. */
  explanation: ExplanationState;
}) {
  return (
    <View style={styles.card}>
      <View style={styles.headerRow}>
        <View style={styles.headerText}>
          <Text style={styles.name}>
            {speciesName} {count}마리
          </Text>
          <Text style={styles.score}>합사 적합도 {result.score}점</Text>
        </View>
        <StatusBadge stage={result.stage} />
      </View>

      {/* 🔴 "AI 분석 요약" 이 아니다. 이 문장은 서버의 규칙 판정이 만든다
          (CohabitationJudge.summarize — stage 3분기 고정 문구). LLM 해설은 별도
          엔드포인트로 따로 오고, 그때 이 아래에 자기 카드를 갖는다. 라벨을 붙여두면
          모델이 붙기 전까지 사용자에게 거짓말을 하는 자리가 된다. */}
      {/* 🔴 아이콘에 색을 주지 않는다(글자와 같은 남색). 특히 **AI 파랑
          (colors.chartLine)을 쓰지 않는다** — 그 파랑은 "모델이 쓴 글" 표시라서,
          규칙 판정 문구에 붙이면 위 주석이 막으려는 착각을 색으로 되살린다.
          등급색도 쓰지 않는다 — 등급은 오른쪽 위 뱃지가 이미 말한다. */}
      <View style={styles.summaryBox}>
        <View style={styles.summaryHeader}>
          <Ionicons
            name="clipboard"
            size={13}
            color={colors.aiSummaryText}
          />
          <Text style={styles.summaryLabel}>판정 요약</Text>
        </View>
        <Text style={styles.summaryText}>{result.summary}</Text>
      </View>

      <AiExplanation explanation={explanation} />

      <Text style={styles.sectionTitle}>기존 사육 생물별 판정</Text>
      <View style={styles.pairwiseList}>
        {result.pairwise.map((p, i) => (
          <View key={p.targetName}>
            {i > 0 && <View style={styles.divider} />}
            <View style={styles.pairwiseRow}>
              <StatusBadge stage={p.stage} />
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
    fontFamily: "Pretendard-Bold",
    color: colors.aiSummaryText,
  },

  summaryText: {
    fontSize: 13,
    lineHeight: 19,
    color: colors.aiSummaryText,
  },

  sectionTitle: {
    fontSize: 12,
    fontFamily: "Pretendard-Bold",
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
