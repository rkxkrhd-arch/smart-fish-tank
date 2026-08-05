import { Ionicons } from "@expo/vector-icons";
import { StyleSheet, Switch, View } from "react-native";

import { Text } from "@/components/text";
import { colors } from "@/constants/theme";

/**
 * 자동제어 한 줄.
 *
 * 센서 축 단위라 "무엇이 움직이는지"를 부제로 같이 보여준다.
 * "수온 자동제어" 만 있으면 히터가 켜지는 건지 냉각팬이 켜지는 건지 알 수 없다.
 *
 * <h2>꺼진 줄은 아이콘·글자까지 회색으로 내린다</h2>
 *
 * 스위치만 회색이던 때는 아이콘 칩이 켜짐과 똑같은 시안색으로 남아서, 줄 전체를 훑으면
 * 꺼진 줄도 켜져 보였다. 홈 화면 장치 칸(components/device-button.tsx)이 이미 같은
 * 규칙(`offTint`·`offIcon`)을 쓰므로 색을 맞춘다 — 같은 장치가 두 화면에서 다른 색으로
 * 꺼져 있으면 안 된다.
 *
 * 🔴 `disabled`(저장 대기 중 잠금)와 섞지 않는다. 잠금은 **일시적인 상태**고 꺼짐은
 *    사용자가 정한 값이다. 잠금까지 회색으로 그리면 네트워크가 느린 동안 켜 둔 장치가
 *    꺼진 것처럼 보인다.
 */
export function AutoControlBlock({
  icon,
  label,
  sub,
  on,
  onChange,
  disabled = false,
}: {
  icon: keyof typeof Ionicons.glyphMap;
  label: string;
  /** 이 설정이 실제로 움직이는 장치 이름. */
  sub: string;
  on: boolean;
  onChange: (value: boolean) => void;
  /** 저장이 날아가 있는 동안 잠근다. 연타로 서버 상태가 엇갈리는 걸 막는다. */
  disabled?: boolean;
}) {
  return (
    <View style={styles.row}>
      <View
        style={[
          styles.iconChip,
          { backgroundColor: on ? colors.menuIconBg : colors.offTint },
        ]}
      >
        <Ionicons name={icon} size={18} color={on ? colors.white : colors.offIcon} />
      </View>

      <View style={styles.textBox}>
        <Text style={[styles.label, { color: on ? colors.iconDark : colors.offIcon }]}>
          {label}
        </Text>
        <Text style={[styles.sub, { color: on ? colors.textMuted : colors.offIcon }]}>
          {sub}
        </Text>
      </View>

      <Switch
        value={on}
        onValueChange={onChange}
        disabled={disabled}
        trackColor={{ false: colors.offTint, true: colors.iconDark }}
        thumbColor={colors.white}
      />
    </View>
  );
}

const styles = StyleSheet.create({
  row: {
    flexDirection: "row",
    alignItems: "center",
    gap: 12,
    paddingVertical: 14,
  },

  iconChip: {
    width: 36,
    height: 36,
    borderRadius: 10,
    // 배경·글자색은 켜짐/꺼짐에 따라 인라인으로 덮는다.
    alignItems: "center",
    justifyContent: "center",
  },

  textBox: {
    flex: 1,
    gap: 2,
  },

  label: {
    fontSize: 14,
    fontFamily: "Pretendard-Bold",
  },

  sub: {
    fontSize: 11,
    fontFamily: "Pretendard-Medium",
  },
});
