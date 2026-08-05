import { Ionicons } from "@expo/vector-icons";
import { ActivityIndicator, StyleSheet, View } from "react-native";

import { Text } from "@/components/text";
import { colors } from "@/constants/theme";

/**
 * 후보 한 종의 AI 해설 상태.
 *
 * 서버가 모델을 못 불러도 200 + 고정 문구를 주므로 `failed` 는 **네트워크 실패만**이다.
 * 모델 실패는 `ok` 로 오고 문구가 "AI 해설을 지금 만들 수 없습니다..." 다.
 */
export type ExplanationState =
  | { state: "loading" }
  | { state: "ok"; text: string }
  | { state: "failed" };

/**
 * 판정 카드 안의 AI 해설 칸.
 *
 * <h2>🔴 로딩일 때도 자리를 차지한다</h2>
 *
 * 해설이 도착하면 그때 칸을 만드는 방식이면, 아래에 있던 "기존 사육 생물별 판정" 이
 * 사용자가 읽는 도중에 <b>아래로 밀려난다.</b> 판정은 즉시 오고 해설은 2~5초 걸리므로
 * 그 사이가 정확히 사용자가 읽고 있는 시간이다.
 *
 * <h2>실패해도 칸을 남긴다</h2>
 *
 * 조용히 사라지면 사용자는 이 어항에 해설이 원래 없는 줄로 안다. 한 줄이라도 남겨야
 * "못 받았구나" 를 알고 다시 들어와 볼 수 있다.
 */
export function AiExplanation({ explanation }: { explanation: ExplanationState }) {
  return (
    <View style={styles.box}>
      {/* 그래프의 AI 요약 카드와 **같은 아이콘·같은 색**이다(components/graph/ai-summary-card.tsx).
          "이건 모델이 쓴 글" 이라는 표시를 화면마다 다른 모양으로 하면 사용자가 규칙 판정과
          구별하는 법을 두 번 배워야 한다. 한쪽을 바꿀 때 다른 쪽도 같이 본다. */}
      <View style={styles.header}>
        <Ionicons name="sparkles" size={13} color={colors.chartLine} />
        <Text style={styles.label}>AI 해설</Text>
      </View>

      {explanation.state === "loading" && (
        <View style={styles.pending}>
          <ActivityIndicator size="small" color={colors.aiSummaryText} />
          <Text style={styles.pendingText}>해설을 만들고 있어요...</Text>
        </View>
      )}

      {explanation.state === "failed" && (
        <Text style={styles.pendingText}>
          해설을 불러오지 못했어요. 판정 근거는 아래에서 확인해 주세요.
        </Text>
      )}

      {explanation.state === "ok" && (
        <Text style={styles.text}>{explanation.text}</Text>
      )}
    </View>
  );
}

const styles = StyleSheet.create({
  box: {
    backgroundColor: colors.aiSummaryBg,
    borderRadius: 12,
    padding: 12,
    marginBottom: 16,
    gap: 6,
    // 로딩·실패·본문의 높이 차이를 줄여 칸이 덜 흔들리게 한다.
    minHeight: 84,
  },

  header: {
    flexDirection: "row",
    alignItems: "center",
    gap: 6,
  },

  label: {
    fontSize: 11,
    fontFamily: "Pretendard-Bold",
    color: colors.chartLine,
  },

  pending: {
    flexDirection: "row",
    alignItems: "center",
    gap: 8,
  },

  pendingText: {
    fontSize: 12,
    lineHeight: 18,
    color: colors.textMuted,
  },

  text: {
    fontSize: 13,
    lineHeight: 20,
    color: colors.aiSummaryText,
  },
});
