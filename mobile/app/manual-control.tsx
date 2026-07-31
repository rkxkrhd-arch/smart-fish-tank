import DateTimePicker from "@react-native-community/datetimepicker";
import { Ionicons } from "@expo/vector-icons";
import { useRouter } from "expo-router";
import { useState } from "react";
import {
  Alert,
  Platform,
  ScrollView,
  StyleSheet,
  TextInput,
  TouchableOpacity,
  View,
} from "react-native";
import { useSafeAreaInsets } from "react-native-safe-area-context";

import { ControlRow } from "@/components/manual-control/control-row";
import { DeviceBlock } from "@/components/manual-control/device-block";
import { Text } from "@/components/text";
import { colors } from "@/constants/theme";
import {
  DEVICE_CONTROLS,
  INITIAL_AUTO_STATE,
  INITIAL_FEED_TIME,
  INITIAL_MANUAL_STATE,
  INITIAL_SALINITY,
} from "@/constants/manual-control-mock";

function formatTime(date: Date) {
  const h = String(date.getHours()).padStart(2, "0");
  const m = String(date.getMinutes()).padStart(2, "0");
  return `${h}:${m}`;
}

export default function ManualControlScreen() {
  const router = useRouter();
  const insets = useSafeAreaInsets();

  const [autoOn, setAutoOn] = useState(INITIAL_AUTO_STATE);
  const [manualOn, setManualOn] = useState(INITIAL_MANUAL_STATE);
  const [salinity, setSalinity] = useState(INITIAL_SALINITY);
  const [feedTime, setFeedTime] = useState(INITIAL_FEED_TIME);
  const [showTimePicker, setShowTimePicker] = useState(false);

  function handleFeedNow() {
    Alert.alert("급여 시작", "지금 바로 급여를 시작할까요?", [
      { text: "취소", style: "cancel" },
      { text: "급여", onPress: () => Alert.alert("급여 완료", "급여가 실행되었습니다.") },
    ]);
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
        <Text style={styles.title}>수동 제어</Text>
      </View>

      <View style={styles.card}>
        {DEVICE_CONTROLS.map((device, i) => (
          <View key={device.id}>
            {i > 0 && <View style={styles.divider} />}
            <DeviceBlock
              device={device}
              autoOn={autoOn[device.id]}
              onAutoChange={(value) =>
                setAutoOn((prev) => ({ ...prev, [device.id]: value }))
              }
              manualOn={manualOn[device.id]}
              onManualChange={(value) =>
                setManualOn((prev) => ({ ...prev, [device.id]: value }))
              }
              onFeedNow={handleFeedNow}
            />
          </View>
        ))}
      </View>

      <View style={styles.card}>
        <ControlRow icon="layers-outline" label="염분 설정">
          <View style={styles.salinityBox}>
            <TextInput
              style={styles.salinityInput}
              value={salinity}
              keyboardType="decimal-pad"
              maxLength={6}
              onChangeText={setSalinity}
            />
            <Text style={styles.salinityUnit}>SG</Text>
          </View>
        </ControlRow>

        <View style={styles.divider} />

        <ControlRow icon="time-outline" label="급여 시간">
          <TouchableOpacity
            style={styles.timeBtn}
            activeOpacity={0.7}
            onPress={() => setShowTimePicker(true)}
          >
            <Text style={styles.timeBtnText}>{formatTime(feedTime)}</Text>
          </TouchableOpacity>
        </ControlRow>

        {showTimePicker && (
          <DateTimePicker
            value={feedTime}
            mode="time"
            display={Platform.OS === "ios" ? "spinner" : "default"}
            onChange={(_event, selected) => {
              if (Platform.OS !== "ios") setShowTimePicker(false);
              if (selected) setFeedTime(selected);
            }}
          />
        )}

        {showTimePicker && Platform.OS === "ios" && (
          <TouchableOpacity
            style={styles.timeDoneBtn}
            activeOpacity={0.7}
            onPress={() => setShowTimePicker(false)}
          >
            <Text style={styles.timeDoneBtnText}>완료</Text>
          </TouchableOpacity>
        )}
      </View>
    </ScrollView>
  );
}

const styles = StyleSheet.create({
  screen: {
    paddingHorizontal: 16,
    paddingBottom: 32,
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

  card: {
    backgroundColor: colors.bg,
    borderRadius: 16,
    borderWidth: 1,
    borderColor: colors.border,
    paddingHorizontal: 14,
    marginBottom: 12,
  },

  divider: {
    height: 1,
    backgroundColor: colors.border,
  },

  salinityBox: {
    flexDirection: "row",
    alignItems: "center",
    gap: 6,
    borderWidth: 1,
    borderColor: colors.border,
    borderRadius: 10,
    paddingHorizontal: 12,
    paddingVertical: 8,
  },

  salinityInput: {
    fontSize: 14,
    fontFamily: "Pretendard-SemiBold",
    color: colors.text,
    padding: 0,
    minWidth: 48,
    textAlign: "right",
  },

  salinityUnit: {
    fontSize: 12,
    color: colors.textMuted,
  },

  timeBtn: {
    borderWidth: 1,
    borderColor: colors.border,
    borderRadius: 10,
    paddingHorizontal: 14,
    paddingVertical: 8,
  },

  timeBtnText: {
    fontSize: 14,
    fontFamily: "Pretendard-SemiBold",
    color: colors.text,
  },

  timeDoneBtn: {
    alignItems: "center",
    paddingVertical: 12,
    marginBottom: 8,
  },

  timeDoneBtnText: {
    fontSize: 14,
    fontFamily: "Pretendard-Bold",
    color: colors.menuIconBg,
  },
});
