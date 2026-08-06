import { Ionicons } from "@expo/vector-icons";
import { StyleSheet, TouchableOpacity, View } from "react-native";

import { Text } from "@/components/text";
import { colors } from "@/constants/theme";
import { stageStyle, typeIcon } from "@/constants/alert-stage";
import { Alert } from "@/lib/api/alerts";

/**
 * 알림 카드.
 *
 * 🔴 **상세 화면이 없다.** 모든 알림이 목록에서 끝난다 — 카드를 눌러도 읽음 처리만
 *    하고 어디로도 가지 않는다(S15P11E205-284).
 *
 *    예전에는 `BEHAVIOR` 만 상세로 보내면서 오른쪽에 `chevron-forward` 화살표를
 *    그렸다. 그 상세 화면은 본문이 목업이었고 실제 API 가 붙은 적이 없다.
 *    화살표만 남기면 **누르면 뭔가 나온다고 말해놓고 아무 일도 안 일어난다** —
 *    없는 기능을 있는 것처럼 보이게 하는 쪽이 아예 없는 것보다 나쁘다.
 */
export function NotificationCard({
  item,
  onPress,
  onDelete,
}: {
  item: Alert;
  onPress: () => void;
  /** 없으면 삭제 버튼을 그리지 않는다. */
  onDelete?: () => void;
}) {
  const style = stageStyle(item.stage);

  // 읽은 알림은 색을 뺀다. 단계 색을 그대로 두면 읽어도 빨간 테두리라 목록이 시끄럽다.
  const borderColor = item.read ? colors.border : style.accent;
  const chipBg = item.read ? colors.offTint : style.tint;
  const chipIcon = item.read ? colors.offIcon : style.accent;
  const titleColor = item.read ? colors.textMuted : colors.iconDark;

  return (
    <TouchableOpacity
      style={[styles.card, { borderColor }]}
      activeOpacity={0.7}
      onPress={onPress}
    >
      <View style={[styles.iconChip, { backgroundColor: chipBg }]}>
        <Ionicons name={typeIcon(item.type)} size={18} color={chipIcon} />
      </View>

      <View style={styles.body}>
        {/* 줄 수를 자르지 않는다. 알림 본문에 수치·정상 범위가 같이 들어 있어
            뒤가 잘리면 정작 필요한 값을 못 본다. */}
        <Text style={[styles.title, { color: titleColor }]}>{item.title}</Text>
        <Text style={styles.desc}>{item.body}</Text>
        <Text style={styles.time}>{formatTime(item.triggeredAt)}</Text>
      </View>

      {onDelete && (
        <TouchableOpacity
          style={styles.deleteBtn}
          activeOpacity={0.7}
          // 아이콘이 작아서 터치 영역을 넓혀준다. 카드 전체를 누르는 것과 붙어 있어
          // 좁으면 "지우려다 상세로 들어가는" 오작동이 난다.
          hitSlop={10}
          onPress={onDelete}
        >
          <Ionicons name="trash-outline" size={16} color={colors.textMuted} />
        </TouchableOpacity>
      )}
    </TouchableOpacity>
  );
}

/**
 * 오늘이면 시각만, 아니면 날짜까지.
 *
 * 서버가 주는 값은 판정 시각(triggeredAt)이다. 센서 측정 시각이 아니다 —
 * Pico 시계가 9시간 미래라 그 값은 화면에 쓸 수 없다.
 */
function formatTime(iso: string): string {
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) return "";

  const now = new Date();
  const sameDay =
    date.getFullYear() === now.getFullYear() &&
    date.getMonth() === now.getMonth() &&
    date.getDate() === now.getDate();

  const hh = String(date.getHours()).padStart(2, "0");
  const mm = String(date.getMinutes()).padStart(2, "0");

  if (sameDay) return `오늘 ${hh}:${mm}`;
  return `${date.getMonth() + 1}월 ${date.getDate()}일 ${hh}:${mm}`;
}

const styles = StyleSheet.create({
  card: {
    flexDirection: "row",
    alignItems: "center",
    gap: 12,
    borderWidth: 1.5,
    borderRadius: 16,
    padding: 12,
    marginBottom: 10,
    backgroundColor: colors.bg,
  },

  iconChip: {
    width: 36,
    height: 36,
    borderRadius: 12,
    alignItems: "center",
    justifyContent: "center",
  },

  deleteBtn: {
    width: 28,
    height: 28,
    alignItems: "center",
    justifyContent: "center",
  },

  body: {
    flex: 1,
    gap: 3,
  },

  title: {
    fontSize: 13,
    fontFamily: "Pretendard-SemiBold",
  },

  desc: {
    fontSize: 11,
    fontFamily: "Pretendard-Medium",
    color: colors.textMuted,
  },

  time: {
    fontSize: 10,
    color: colors.textMuted,
  },
});
