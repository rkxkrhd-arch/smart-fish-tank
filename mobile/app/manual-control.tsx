import DateTimePicker from "@react-native-community/datetimepicker";
import { Ionicons } from "@expo/vector-icons";
import { useRouter } from "expo-router";
import { useEffect, useState } from "react";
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

import { AutoControlBlock } from "@/components/manual-control/auto-control-block";
import { ControlRow } from "@/components/manual-control/control-row";
import { Text } from "@/components/text";
import { colors } from "@/constants/theme";
import {
  AUTO_CONTROLS,
  AutoControl,
  INITIAL_AUTO_STATE,
  INITIAL_FEED_TIME,
  INITIAL_SALINITY,
} from "@/constants/manual-control";
import { getTankSettings, updateTankSettings } from "@/lib/api/tank-settings";
import { getSensorTankId, getUserId } from "@/lib/storage";

function formatTime(date: Date) {
  const h = String(date.getHours()).padStart(2, "0");
  const m = String(date.getMinutes()).padStart(2, "0");
  return `${h}:${m}`;
}

export default function ManualControlScreen() {
  const router = useRouter();
  const insets = useSafeAreaInsets();

  const [autoOn, setAutoOn] = useState(INITIAL_AUTO_STATE);
  const [session, setSession] = useState<{
    userId: number;
    tankId: number;
  } | null>(null);
  /** 저장 요청이 날아가 있는 항목. 그 동안 토글을 잠근다. */
  const [pending, setPending] = useState<AutoControl["id"] | null>(null);

  const [salinity, setSalinity] = useState(INITIAL_SALINITY);
  const [feedTime, setFeedTime] = useState(INITIAL_FEED_TIME);
  const [showTimePicker, setShowTimePicker] = useState(false);

  // 자동제어는 하드웨어 어항(센서 어항) 설정이다. 내 어항이 아니다.
  useEffect(() => {
    let cancelled = false;

    (async () => {
      const [userId, tankId] = await Promise.all([
        getUserId(),
        getSensorTankId(),
      ]);
      if (cancelled || userId === null || tankId === null) return;

      setSession({ userId, tankId });

      const settings = await getTankSettings(userId, tankId);
      if (!cancelled && settings) setAutoOn(settings);
    })();

    return () => {
      cancelled = true;
    };
  }, []);

  /**
   * 토글은 누르는 즉시 서버에 보낸다.
   *
   * 화면은 먼저 바꿔두고 실패하면 되돌린다 — 하드웨어가 도는 데 왕복 시간이 걸려서,
   * 응답을 기다렸다 바꾸면 눌러도 반응이 없는 것처럼 보인다.
   */
  async function handleToggle(id: AutoControl["id"], value: boolean) {
    if (session === null || pending !== null) return;

    const before = autoOn;
    const next = { ...autoOn, [id]: value };

    setAutoOn(next);
    setPending(id);

    const ok = await updateTankSettings(session.userId, session.tankId, next);

    setPending(null);
    if (!ok) {
      setAutoOn(before);
      Alert.alert(
        "적용하지 못했어요",
        "네트워크 상태를 확인하고 다시 시도해주세요.",
      );
    }
  }

  function handleSaveSalinity() {
    const value = Number(salinity);
    if (!Number.isFinite(value) || value <= 0) {
      Alert.alert("염분을 확인해주세요", "숫자로 입력해주세요. 예: 1.023");
      return;
    }

    // TODO: 저장 API 가 아직 없다. tank_setting 에 target_salinity_min/max 컬럼은
    //       있지만 이를 노출하는 엔드포인트가 백엔드에 없다.
    Alert.alert("아직 저장할 수 없어요", "염분 설정 API가 준비되면 연결됩니다.");
  }

  function handleSaveFeedTime() {
    // TODO: 급여 예약 API 가 아직 없다. 하드웨어도 급여 기능이 꺼져 있다
    //       (smartFishTank_HW/docs/pico-pinmap.md).
    Alert.alert("아직 저장할 수 없어요", "급여 예약 API가 준비되면 연결됩니다.");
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
              disabled={session === null || pending !== null}
              onChange={(value) => handleToggle(control.id, value)}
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
          <View style={styles.valueRow}>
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

            <TouchableOpacity
              style={styles.rowSaveBtn}
              activeOpacity={0.7}
              onPress={handleSaveSalinity}
            >
              <Text style={styles.rowSaveBtnText}>저장</Text>
            </TouchableOpacity>
          </View>
        </ControlRow>

        <View style={styles.divider} />

        <ControlRow icon="time-outline" label="급여 시간">
          <View style={styles.valueRow}>
            <TouchableOpacity
              style={styles.timeBtn}
              activeOpacity={0.7}
              onPress={() => setShowTimePicker(true)}
            >
              <Text style={styles.timeBtnText}>{formatTime(feedTime)}</Text>
            </TouchableOpacity>

            <TouchableOpacity
              style={styles.rowSaveBtn}
              activeOpacity={0.7}
              onPress={handleSaveFeedTime}
            >
              <Text style={styles.rowSaveBtnText}>저장</Text>
            </TouchableOpacity>
          </View>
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

  valueRow: {
    flexDirection: "row",
    alignItems: "center",
    gap: 8,
  },

  rowSaveBtn: {
    backgroundColor: colors.text,
    borderRadius: 10,
    paddingHorizontal: 14,
    paddingVertical: 9,
  },

  rowSaveBtnText: {
    fontSize: 13,
    fontFamily: "Pretendard-SemiBold",
    color: colors.white,
  },
});
