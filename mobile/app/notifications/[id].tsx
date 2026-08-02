import { Ionicons } from "@expo/vector-icons";
import { useLocalSearchParams, useRouter } from "expo-router";
import { useEffect } from "react";
import { ScrollView, StyleSheet, TouchableOpacity, View } from "react-native";
import { useSafeAreaInsets } from "react-native-safe-area-context";

import { AiSummaryCard } from "@/components/graph/ai-summary-card";
import { Text } from "@/components/text";
import { colors } from "@/constants/theme";
import { AI_BEHAVIOR_DETAILS } from "@/constants/ai-behavior-detail-mock";
import { markAlertRead } from "@/lib/api/alerts";
import { getUserId } from "@/lib/storage";

/**
 * 이상 행동 알림 상세.
 *
 * ⚠️ 본문은 아직 목업이다(`AI_BEHAVIOR_DETAILS`).
 *    `GET /api/v1/alerts/{alertId}/ai-report` 가 나오면 그걸로 교체한다.
 *    AI 쪽 활동량 실측값이 계속 0이라 백엔드도 붙이지 못한 상태다.
 */
export default function NotificationDetailScreen() {
  const router = useRouter();
  const insets = useSafeAreaInsets();
  const { id } = useLocalSearchParams<{ id: string }>();

  const detail = id ? AI_BEHAVIOR_DETAILS[id] : undefined;

  // 푸시를 탭해 바로 들어오는 경로가 있어 여기서도 읽음 처리를 한다.
  // 목록을 거쳐 들어온 경우 중복 호출이 되지만 서버가 멱등이라 문제없다.
  useEffect(() => {
    const alertId = Number(id);
    if (!Number.isInteger(alertId) || alertId <= 0) return;

    (async () => {
      const userId = await getUserId();
      if (userId !== null) markAlertRead(userId, alertId);
    })();
  }, [id]);

  if (!detail) {
    return (
      <View
        style={[
          styles.screen,
          styles.notFound,
          { paddingTop: insets.top + 16 },
        ]}
      >
        <Text style={styles.notFoundText}>알림을 찾을 수 없습니다.</Text>
      </View>
    );
  }

  return (
    <ScrollView
      style={{ backgroundColor: colors.bg }}
      contentContainerStyle={[styles.screen, { paddingTop: insets.top + 16 }]}
    >
      <View style={styles.header}>
        <TouchableOpacity
          style={styles.backBtn}
          activeOpacity={0.7}
          onPress={() => router.back()}
        >
          <Ionicons name="arrow-back" size={20} color={colors.iconDark} />
        </TouchableOpacity>
        <Text style={styles.title}>알림</Text>
      </View>

      <View style={styles.iconChip}>
        <Ionicons name="pulse-outline" size={22} color={colors.white} />
      </View>

      <View style={styles.titleRow}>
        <Text style={styles.detailTitle}>{detail.title}</Text>
        <Text style={styles.time}>발생 시각 · {detail.time}</Text>
      </View>
      <Text style={styles.desc}>{detail.desc}</Text>

      <View style={styles.divider} />

      <Text style={styles.sectionLabel}>
        {detail.currentLabel} · {detail.baselineLabel}
      </Text>
      <View style={styles.statRow}>
        <View style={styles.statBox}>
          <Text style={styles.statLabel}>{detail.currentLabel}</Text>
          <Text style={[styles.statValue, styles.statValueWarning]}>
            {detail.currentValue}
          </Text>
        </View>
        <View style={[styles.statBox, styles.statBoxWide]}>
          <Text style={styles.statLabel}>{detail.baselineLabel}</Text>
          <Text style={styles.statValue}>{detail.baselineValue}</Text>
        </View>
      </View>

      <Text style={styles.sectionLabel}>AI 분석 요약</Text>
      <AiSummaryCard text={detail.aiSummary} />

      <Text style={[styles.sectionLabel, styles.recommendLabel]}>권장 조치</Text>
      <View style={styles.recommendCard}>
        {detail.recommendations.map((rec, i) => (
          <Text key={i} style={styles.recommendText}>
            · {rec}
          </Text>
        ))}
      </View>

      <View style={styles.buttonsRow}>
        <TouchableOpacity
          style={styles.btnOutline}
          activeOpacity={0.7}
          onPress={() => router.back()}
        >
          <Text style={styles.btnOutlineText}>뒤로 가기</Text>
        </TouchableOpacity>
        <TouchableOpacity
          style={styles.btnFilled}
          activeOpacity={0.7}
          onPress={() => router.back()}
        >
          <Text style={styles.btnFilledText}>확인</Text>
        </TouchableOpacity>
      </View>
    </ScrollView>
  );
}

const styles = StyleSheet.create({
  screen: {
    paddingHorizontal: 16,
    paddingBottom: 32,
  },

  notFound: {
    alignItems: "center",
    justifyContent: "center",
  },

  notFoundText: {
    color: colors.textMuted,
  },

  header: {
    flexDirection: "row",
    alignItems: "center",
    gap: 12,
    marginBottom: 16,
  },

  backBtn: {
    width: 40,
    height: 40,
    borderRadius: 20,
    borderWidth: 1,
    borderColor: colors.border,
    alignItems: "center",
    justifyContent: "center",
  },

  title: {
    fontSize: 20,
    fontFamily: "Pretendard-Bold",
    color: colors.text,
  },

  iconChip: {
    width: 40,
    height: 40,
    borderRadius: 14,
    backgroundColor: colors.menuIconBg,
    alignItems: "center",
    justifyContent: "center",
    marginBottom: 16,
  },

  titleRow: {
    flexDirection: "row",
    justifyContent: "space-between",
    alignItems: "flex-end",
    marginBottom: 6,
  },

  detailTitle: {
    fontSize: 18,
    fontFamily: "Pretendard-Bold",
    color: colors.text,
  },

  time: {
    fontSize: 11,
    color: colors.textMuted,
  },

  desc: {
    fontSize: 12,
    color: colors.textMuted,
    marginBottom: 20,
  },

  divider: {
    height: 1,
    backgroundColor: colors.border,
    marginBottom: 20,
  },

  sectionLabel: {
    fontSize: 13,
    fontFamily: "Pretendard-Bold",
    color: colors.text,
    marginBottom: 10,
  },

  recommendLabel: {
    marginTop: 16,
  },

  statRow: {
    flexDirection: "row",
    gap: 12,
    marginBottom: 20,
  },

  statBox: {
    backgroundColor: colors.tankStatBg,
    borderRadius: 10,
    padding: 12,
    minWidth: 90,
  },

  statBoxWide: {
    flex: 1,
  },

  statLabel: {
    fontSize: 11,
    color: colors.textMuted,
    marginBottom: 6,
  },

  statValue: {
    fontSize: 20,
    fontFamily: "Pretendard-Bold",
    color: colors.text,
  },

  statValueWarning: {
    color: "#f59e0b",
  },

  recommendCard: {
    backgroundColor: colors.aiSummaryBg,
    borderRadius: 14,
    padding: 14,
    gap: 6,
    marginBottom: 24,
  },

  recommendText: {
    fontSize: 12,
    lineHeight: 18,
    color: colors.aiSummaryText,
  },

  buttonsRow: {
    flexDirection: "row",
    gap: 12,
  },

  btnOutline: {
    flex: 1,
    height: 48,
    borderRadius: 14,
    borderWidth: 1,
    borderColor: colors.iconDark,
    alignItems: "center",
    justifyContent: "center",
  },

  btnOutlineText: {
    fontSize: 14,
    fontFamily: "Pretendard-SemiBold",
    color: colors.iconDark,
  },

  btnFilled: {
    flex: 1,
    height: 48,
    borderRadius: 14,
    backgroundColor: colors.iconDark,
    alignItems: "center",
    justifyContent: "center",
  },

  btnFilledText: {
    fontSize: 14,
    fontFamily: "Pretendard-SemiBold",
    color: colors.white,
  },
});
