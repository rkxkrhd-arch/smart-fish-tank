import { Ionicons } from "@expo/vector-icons";
import { StyleSheet, Switch, TouchableOpacity, View } from "react-native";

import { Text } from "@/components/text";
import { colors } from "@/constants/theme";
import { DeviceControl } from "@/constants/manual-control-mock";

export function DeviceBlock({
  device,
  autoOn,
  onAutoChange,
  manualOn,
  onManualChange,
  onFeedNow,
}: {
  device: DeviceControl;
  autoOn: boolean;
  onAutoChange: (value: boolean) => void;
  manualOn?: boolean;
  onManualChange?: (value: boolean) => void;
  onFeedNow?: () => void;
}) {
  return (
    <View style={styles.block}>
      <View style={styles.topRow}>
        <View style={styles.iconChip}>
          <Ionicons name={device.icon} size={18} color={colors.white} />
        </View>

        <Text style={styles.label}>{device.label}</Text>

        <Text style={styles.autoLabel}>자동제어</Text>
        <Switch
          value={autoOn}
          onValueChange={onAutoChange}
          trackColor={{ false: colors.offTint, true: colors.iconDark }}
          thumbColor={colors.white}
        />
      </View>

      <View style={styles.manualRow}>
        <Text style={styles.manualLabel}>수동 작동</Text>

        {device.momentary ? (
          <TouchableOpacity
            style={styles.feedBtn}
            activeOpacity={0.7}
            onPress={onFeedNow}
          >
            <Text style={styles.feedBtnText}>지금 급여</Text>
          </TouchableOpacity>
        ) : (
          <Switch
            value={manualOn}
            onValueChange={onManualChange}
            trackColor={{ false: colors.offTint, true: colors.onIcon }}
            thumbColor={colors.white}
          />
        )}
      </View>
    </View>
  );
}

const styles = StyleSheet.create({
  block: {
    paddingVertical: 12,
  },

  topRow: {
    flexDirection: "row",
    alignItems: "center",
    gap: 12,
  },

  iconChip: {
    width: 36,
    height: 36,
    borderRadius: 10,
    backgroundColor: colors.menuIconBg,
    alignItems: "center",
    justifyContent: "center",
  },

  label: {
    flex: 1,
    fontSize: 14,
    fontFamily: "Pretendard-SemiBold",
    color: colors.iconDark,
  },

  autoLabel: {
    fontSize: 12,
    color: colors.textMuted,
  },

  manualRow: {
    flexDirection: "row",
    alignItems: "center",
    justifyContent: "space-between",
    paddingLeft: 48,
    paddingTop: 2,
  },

  manualLabel: {
    fontSize: 12,
    color: colors.textMuted,
  },

  feedBtn: {
    backgroundColor: colors.onTint,
    borderRadius: 8,
    paddingHorizontal: 12,
    paddingVertical: 6,
  },

  feedBtnText: {
    fontSize: 12,
    fontFamily: "Pretendard-SemiBold",
    color: colors.onBorder,
  },
});
