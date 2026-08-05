import { Ionicons } from "@expo/vector-icons";
import { StyleSheet, View } from "react-native";

import { StatusBadge } from "@/components/status-badge";
import { Text } from "@/components/text";
import { AlertStage } from "@/constants/alert-stage";
import { colors } from "@/constants/theme";

export type WaterParam = {
  id: string;
  label: string;
  /** 표시할 값. 못 받았으면 `"—"` 다. 0 이나 그럴듯한 기본값으로 채우지 않는다. */
  value: string;
  /** 값이 없으면 단위도 숨긴다 — `"— °C"` 는 값이 있는 것처럼 읽힌다. */
  unit: string;
  /** `null` 이면 값을 못 받은 것이다. "정상" 과 구분된다. */
  stage: AlertStage | null;
  icon: keyof typeof Ionicons.glyphMap;
  /** 연한 배경색. `stageColors()` 가 준다. */
  stageTint: string;
  /** 진한 강조색. 아이콘·라벨·테두리가 **같은 색을 쓴다**. `stageColors()` 가 준다. */
  stageAccent: string;
};

/**
 * 수질 한 칸.
 *
 * 라벨(수온·pH·…)이 카드 맨 위, 아이콘 바로 옆에 온다. 값 아래 있을 때는
 * 이름이 카드 중간에 묻혀서 "이 숫자가 뭔지" 를 한 번 더 찾아 읽어야 했다.
 *
 * 라벨 글자색과 테두리 모두 등급 강조색이다. 색이 세 군데(아이콘·라벨·테두리)에서
 * 같은 말을 하므로, 4칸 중 문제 있는 칸이 멀리서도 먼저 보인다.
 *
 * 🔴 라벨은 등급색을 쓰더라도 **글자만으로도 읽히는 굵기**여야 한다(Bold). 색이 유일한
 *    단서가 되면 색약 사용자에게는 아무 정보가 없는 칸이 된다 — 뱃지 글자("주의")를
 *    함께 두는 이유도 같다.
 */
/**
 * 손볼 게 있는 칸만 테두리를 물들인다.
 *
 * 🔴 정상·모름은 회색 테두리를 그대로 쓴다. 네 칸 전부에 색 테두리를 두르면 색이
 *    "이 칸을 보라" 는 신호가 아니라 그냥 장식이 되고, 주의 하나가 떴을 때 눈에
 *    안 들어온다. 라벨 글자색은 정상도 초록으로 칠하지만(등급을 항상 읽게), 테두리는
 *    예외 신호 전용이다.
 */
const TINTED_BORDER: AlertStage[] = ["CAUTION", "WARNING", "DANGER"];

export function WaterCard({ item }: { item: WaterParam }) {
  const borderColor =
    item.stage !== null && TINTED_BORDER.includes(item.stage)
      ? item.stageAccent
      : colors.border;

  return (
    <View style={[styles.card, { borderColor }]}>
      <View style={styles.top}>
        <View style={[styles.iconChip, { backgroundColor: item.stageTint }]}>
          <Ionicons name={item.icon} size={16} color={item.stageAccent} />
        </View>

        {/* 라벨이 긴 칸("암모니아")에서도 뱃지를 밀어내지 않게 라벨만 줄인다. */}
        <Text
          style={[styles.label, { color: item.stageAccent }]}
          numberOfLines={1}
        >
          {item.label}
        </Text>

        <StatusBadge stage={item.stage} />
      </View>

      <View style={styles.valueRow}>
        <Text style={styles.value}>{item.value}</Text>
        {!!item.unit && <Text style={styles.unit}>{item.unit}</Text>}
      </View>
    </View>
  );
}

const styles = StyleSheet.create({
  card: {
    flexGrow: 1,
    flexBasis: "47%",
    backgroundColor: colors.bg,
    borderRadius: 16,
    borderWidth: 1,
    borderColor: colors.border,
    padding: 14,
  },

  top: {
    flexDirection: "row",
    alignItems: "center",
    gap: 6,
    marginBottom: 10,
  },

  iconChip: {
    width: 28,
    height: 28,
    borderRadius: 8,
    alignItems: "center",
    justifyContent: "center",
  },

  label: {
    // 남는 폭을 라벨이 먹어서 뱃지를 오른쪽 끝으로 민다.
    flex: 1,
    fontSize: 14,
    fontFamily: "Pretendard-Bold",
    // 색은 등급에 따라 인라인으로 덮는다.
  },

  valueRow: {
    flexDirection: "row",
    alignItems: "baseline",
    gap: 3,
    // 라벨이 위로 올라가 값이 카드 아래쪽에 혼자 남는다. 뱃지 오른쪽 끝과
    // 시선이 겹치지 않게 왼쪽 정렬만 유지한다.
    marginTop: "auto",
  },

  value: {
    fontSize: 26,
    fontFamily: "Pretendard-Bold",
    color: colors.text,
  },

  unit: {
    fontSize: 13,
    fontFamily: "Pretendard-Medium",
    color: colors.textMuted,
  },
});
