import { Ionicons } from "@expo/vector-icons";
import { StyleSheet, View } from "react-native";

import { colors, shadows } from "@/constants/theme";
import { Text } from "@/components/text";

export type Device = {
  id: string;
  label: string;
  icon: keyof typeof Ionicons.glyphMap;
  on: boolean;
  sub: string;
};

export function DeviceButton({ item }: { item: Device }) {
  const borderColor = item.on ? colors.onBorder : colors.offBorder;
  const iconBg = item.on ? colors.onTint : colors.offTint;
  const iconColor = item.on ? colors.onIcon : colors.offIcon;
  const textColor = item.on ? colors.text : colors.offIcon;
  const subColor = item.on ? colors.onBorder : colors.offIcon;

  return (
    <View style={[styles.btn, { borderColor }]}>
      <View style={[styles.iconChip, { backgroundColor: iconBg }]}>
        <Ionicons name={item.icon} size={16} color={iconColor} />
      </View>

      <Text style={[styles.label, { color: textColor }]} numberOfLines={1}>
        {item.label}
      </Text>

      <Text style={[styles.sub, { color: subColor }]} numberOfLines={1}>
        {item.sub}
      </Text>
    </View>
  );
}

const styles = StyleSheet.create({
  btn: {
    flex: 1,
    // 🔴 그림자를 그리려면 배경색이 있어야 한다. 예전엔 배경이 아예 없었는데, 화면
    //    배경이 흰색이라 흰 칸처럼 보였을 뿐 실제로는 투명이었다 — 그 상태로는
    //    안드로이드에서 `elevation` 이 그릴 면이 없어 그림자가 통째로 안 나온다.
    //    (constants/theme.tsx 의 shadows 주석)
    backgroundColor: colors.bg,
    borderWidth: 1,
    borderRadius: 14,
    alignItems: "center",
    paddingVertical: 12,
    gap: 6,
    ...shadows.card,
  },

  iconChip: {
    width: 28,
    height: 28,
    borderRadius: 8,
    alignItems: "center",
    justifyContent: "center",
  },

  label: {
    fontSize: 10,
    // 장치 이름이 이 칸의 핵심이다. 10px 로 작은 자리라 Regular 로는 ON/OFF(Bold)
    // 보다 뒤로 물러나 보였다 — 무엇을 켜고 끄는지가 먼저 읽혀야 한다.
    fontFamily: "Pretendard-Bold",
  },

  sub: {
    fontSize: 9,
    fontFamily: "Pretendard-Bold",
  },
});
