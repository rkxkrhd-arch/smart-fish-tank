import { StyleSheet, View } from "react-native";

import { Text } from "@/components/text";
import {
  AlertStage,
  ALERT_STAGE_STYLE,
  UNKNOWN_STAGE_STYLE,
} from "@/constants/alert-stage";

/**
 * 상태 뱃지.
 *
 * `stage` 가 `null` 이면 **값을 못 받은 것**이다. 그때 "정상" 으로 그리면 안 된다 —
 * 센서가 죽어 있는데 화면이 괜찮다고 말하는 상태가 되고, 그건 위험한 방향의 거짓말이다.
 */
export function StatusBadge({ stage }: { stage: AlertStage | null }) {
  const cfg = stage === null ? UNKNOWN_STAGE_STYLE : ALERT_STAGE_STYLE[stage];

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
    // 상태 글자는 색과 함께 등급을 말하는 유일한 문자 단서다. 10px 로 작아서
    // Bold 여야 옆 라벨(Bold 14px)에 눌리지 않는다.
    fontFamily: "Pretendard-Bold",
  },
});
