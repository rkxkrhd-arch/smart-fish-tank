import { Ionicons } from "@expo/vector-icons";
import { StyleSheet, Switch, View } from "react-native";

import { Text } from "@/components/text";
import { colors } from "@/constants/theme";

/**
 * 자동제어 한 줄.
 *
 * 센서 축 단위라 "무엇이 움직이는지"를 부제로 같이 보여준다.
 * "수온 자동제어" 만 있으면 히터가 켜지는 건지 냉각팬이 켜지는 건지 알 수 없다.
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
      <View style={styles.iconChip}>
        <Ionicons name={icon} size={18} color={colors.white} />
      </View>

      <View style={styles.textBox}>
        <Text style={styles.label}>{label}</Text>
        <Text style={styles.sub}>{sub}</Text>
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
    backgroundColor: colors.menuIconBg,
    alignItems: "center",
    justifyContent: "center",
  },

  textBox: {
    flex: 1,
    gap: 2,
  },

  label: {
    fontSize: 14,
    fontFamily: "Pretendard-SemiBold",
    color: colors.iconDark,
  },

  sub: {
    fontSize: 11,
    fontFamily: "Pretendard-Medium",
    color: colors.textMuted,
  },
});
