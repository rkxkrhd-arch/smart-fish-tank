import { Ionicons } from "@expo/vector-icons";
import { ActivityIndicator, StyleSheet, TouchableOpacity, View } from "react-native";

import { Text } from "@/components/text";
import { colors } from "@/constants/theme";

/**
 * 마지막 갱신 시각 + 새로고침 버튼.
 *
 * 캐시를 쓰는 화면이라 "지금 보는 게 언제 것인지" 를 같이 보여줘야 한다.
 * 시각 없이 버튼만 있으면 사용자가 눌러야 할지 판단할 수 없다.
 */
export function RefreshRow({
  updatedAt,
  loading,
  onRefresh,
}: {
  updatedAt: number | null;
  loading: boolean;
  onRefresh: () => void;
}) {
  return (
    <View style={styles.row}>
      <Text style={styles.label}>
        {updatedAt === null ? "불러오는 중" : `마지막 갱신 ${formatTime(updatedAt)}`}
      </Text>

      <TouchableOpacity
        style={styles.btn}
        activeOpacity={0.7}
        onPress={onRefresh}
        disabled={loading}
        hitSlop={8}
      >
        {loading ? (
          <ActivityIndicator size="small" color={colors.textMuted} />
        ) : (
          <Ionicons name="refresh" size={15} color={colors.textMuted} />
        )}
      </TouchableOpacity>
    </View>
  );
}

function formatTime(ms: number): string {
  const d = new Date(ms);
  return `${String(d.getHours()).padStart(2, "0")}:${String(d.getMinutes()).padStart(2, "0")}`;
}

const styles = StyleSheet.create({
  row: {
    flexDirection: "row",
    alignItems: "center",
    gap: 6,

    // 제목과 같은 줄에 오지만 눈높이는 한 단 아래다 — 제목의 무게를 뺏지 않으려고
    // 살짝 내려 앉힌다. `position: relative` + `top` 이라 옆 요소 배치는 안 밀린다.
    position: "relative",
    top: 4,
  },

  label: {
    fontSize: 11,
    fontFamily: "Pretendard-Medium",
    color: colors.textMuted,
  },

  btn: {
    width: 22,
    height: 22,
    alignItems: "center",
    justifyContent: "center",
  },
});
