import { Ionicons } from "@expo/vector-icons";
import { ScrollView, StyleSheet, View } from "react-native";

import { Text } from "@/components/text";
import { colors } from "@/constants/theme";

const BODY_LINE_HEIGHT = 19;

/** 본문에 내주는 줄 수. 이 줄 수를 넘는 글은 잘리지 않고 안에서 스크롤된다. */
const BODY_LINES = 5;

/** 본문 영역의 최대 높이. 카드가 예약된 자리를 넘지 않게 하는 유일한 상한이다. */
const BODY_MAX_HEIGHT = BODY_LINE_HEIGHT * BODY_LINES;

/**
 * 그래프 화면이 이 카드에 미리 잡아 두는 높이(마진 포함).
 *
 * 그래프 화면은 스크롤이 없는 한 화면짜리 레이아웃이라, 요약이 2~5초 뒤에 도착할 때
 * 카드가 커지면 **위의 차트가 그만큼 찌그러진다.** 그래서 도착 전부터 자리를 잡아 둔다.
 *
 * 안쪽 = 패딩 14×2 + 라벨 줄 16 + gap 6 + 본문 {@link BODY_MAX_HEIGHT}, 밖 = marginTop 12.
 *
 * 🔴 본문 높이를 여기서 다시 계산하지 마라. 카드가 이 값보다 커지면 화면 밖으로 나가는데,
 *    그걸 막는 건 카드 쪽 `maxHeight` 하나뿐이고 두 식이 갈리면 그 상한이 무의미해진다.
 */
export const AI_SUMMARY_MAX_HEIGHT = 12 + 14 * 2 + 16 + 6 + BODY_MAX_HEIGHT;

/**
 * AI 요약 카드.
 *
 * @param scrollable 본문을 {@link BODY_LINES} 줄로 제한하고 **넘치는 만큼 안에서 굴려
 *   읽게** 한다. 카드가 자리를 예약해 둔 화면(그래프)에서 켠다.
 *
 *   🔴 화면 전체가 스크롤되는 곳에서는 켜지 않는다(알림 상세). 스크롤 영역이 겹치면
 *      사용자가 카드 위에서 손가락을 움직였을 때 페이지가 움직일지 카드가 움직일지가
 *      운에 달린다. 그런 화면은 카드가 그냥 늘어나면 되고, 그게 이미 기본 동작이다.
 */
export function AiSummaryCard({
  text,
  scrollable = false,
}: {
  text: string;
  scrollable?: boolean;
}) {
  return (
    <View style={styles.card}>
      <View style={styles.labelRow}>
        <Ionicons name="sparkles" size={13} color={colors.chartLine} />
        <Text style={styles.label}>AI 요약</Text>
      </View>

      {/* 🔴 `numberOfLines={5}` 가 여기 있었다. 지웠다 — 모델이 지시문(200자)을 넘기면
          뒷문장이 "…" 로 사라졌고, 그게 하필 조치를 적는 마지막 문장이었다.
          이제 잘리는 대신 굴려서 읽는다. 다시 넣지 마라. */}
      {scrollable ? (
        <ScrollView
          style={styles.bodyScroll}
          // 스크롤이 있는지 없는지는 손가락을 대 보기 전에는 모른다. 막대를 늘 켜 둔다.
          persistentScrollbar
          nestedScrollEnabled
        >
          <Text style={styles.body}>{text}</Text>
        </ScrollView>
      ) : (
        <Text style={styles.body}>{text}</Text>
      )}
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

  /*
   * 🔴 `flex: 1` 이 아니라 `maxHeight` 다.
   *
   * flex 로 두면 스크롤 영역이 부모가 준 높이를 **끝까지 채우려 들어서**, 카드가 자기
   * 내용보다 커지고 그만큼 화면 아래로 밀려 나갔다. maxHeight 는 상한만 정하므로
   * 짧은 요약이면 카드도 짧게 남는다 — 다섯 줄을 넘길 때만 스크롤이 생긴다.
   */
  bodyScroll: {
    maxHeight: BODY_MAX_HEIGHT,
  },

  labelRow: {
    flexDirection: "row",
    alignItems: "center",
    gap: 4,
  },

  label: {
    fontSize: 12,
    fontFamily: "Pretendard-Bold",
    color: colors.chartLine,
  },

  body: {
    fontSize: 13,
    lineHeight: 19,
    color: colors.aiSummaryText,
  },
});
