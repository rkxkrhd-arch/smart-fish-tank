import DateTimePicker from "@react-native-community/datetimepicker";
import { Ionicons } from "@expo/vector-icons";
import { useRouter } from "expo-router";
import { useState } from "react";
import {
  ActivityIndicator,
  Alert,
  Platform,
  ScrollView,
  StyleSheet,
  TextInput,
  TouchableOpacity,
  View,
} from "react-native";
import { useSafeAreaInsets } from "react-native-safe-area-context";

import { AutoControlBlock } from "@/components/manual-control/auto-control-block";
import { ControlRow } from "@/components/manual-control/control-row";
import { Text } from "@/components/text";
import { colors } from "@/constants/theme";
import {
  AUTO_CONTROLS,
  INITIAL_AUTO_STATE,
  INITIAL_FEED_TIME,
  INITIAL_SALINITY,
} from "@/constants/manual-control";

function formatTime(date: Date) {
  const h = String(date.getHours()).padStart(2, "0");
  const m = String(date.getMinutes()).padStart(2, "0");
  return `${h}:${m}`;
}

export default function ManualControlScreen() {
  const router = useRouter();
  const insets = useSafeAreaInsets();

  const [autoOn, setAutoOn] = useState(INITIAL_AUTO_STATE);
  const [salinity, setSalinity] = useState(INITIAL_SALINITY);
  const [feedTime, setFeedTime] = useState(INITIAL_FEED_TIME);
  const [showTimePicker, setShowTimePicker] = useState(false);
  const [saving, setSaving] = useState(false);

  async function handleSaveSettings() {
    if (saving) return;

    const salinityValue = Number(salinity);
    if (!Number.isFinite(salinityValue) || salinityValue <= 0) {
      Alert.alert("염분을 확인해주세요", "숫자로 입력해주세요. 예: 1.023");
      return;
    }

    setSaving(true);
    // TODO: 백엔드 연동 시 염분·급여 시간 저장 API 호출로 교체.
    //       POST /tanks/{tankId}/salinity, 급여 예약 API 가 필요하다.
    setTimeout(() => {
      setSaving(false);
      Alert.alert("저장했어요", "염분과 급여 시간이 반영됐어요.");
    }, 500);
  }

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
        {AUTO_CONTROLS.map((control, i) => (
          <View key={control.id}>
            {i > 0 && <View style={styles.divider} />}
            <AutoControlBlock
              control={control}
              on={autoOn[control.id]}
              onChange={(value) =>
                setAutoOn((prev) => ({ ...prev, [control.id]: value }))
              }
            />
          </View>
        ))}
      </View>

      <View style={styles.card}>
        <ControlRow icon="restaurant-outline" label="급여">
          <TouchableOpacity
            style={styles.feedBtn}
            activeOpacity={0.7}
            onPress={handleFeedNow}
          >
            <Text style={styles.feedBtnText}>지금 급여</Text>
          </TouchableOpacity>
        </ControlRow>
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

      <TouchableOpacity
        style={[styles.saveBtn, saving && styles.saveBtnDisabled]}
        activeOpacity={0.8}
        disabled={saving}
        onPress={handleSaveSettings}
      >
        {saving ? (
          <ActivityIndicator color={colors.white} />
        ) : (
          <Text style={styles.saveBtnText}>저장</Text>
        )}
      </TouchableOpacity>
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

  feedBtn: {
    backgroundColor: colors.onTint,
    borderRadius: 10,
    paddingHorizontal: 14,
    paddingVertical: 8,
  },

  feedBtnText: {
    fontSize: 13,
    fontFamily: "Pretendard-SemiBold",
    color: colors.onBorder,
  },

  saveBtn: {
    backgroundColor: colors.text,
    borderRadius: 14,
    paddingVertical: 16,
    alignItems: "center",
    marginTop: 4,
  },

  saveBtnDisabled: {
    opacity: 0.6,
  },

  saveBtnText: {
    fontSize: 15,
    fontFamily: "Pretendard-Bold",
    color: colors.white,
  },
});
