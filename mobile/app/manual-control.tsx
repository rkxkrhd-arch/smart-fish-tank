import { Ionicons } from "@expo/vector-icons";
import { useRouter } from "expo-router";
import { useEffect, useState } from "react";
import {
  Alert,
  ScrollView,
  StyleSheet,
  TextInput,
  TouchableOpacity,
  View,
} from "react-native";
import { useSafeAreaInsets } from "react-native-safe-area-context";

import { AutoControlBlock } from "@/components/manual-control/auto-control-block";
import { ControlRow } from "@/components/manual-control/control-row";
import { FeedSection } from "@/components/manual-control/feed-section";
import { Text } from "@/components/text";
import { colors } from "@/constants/theme";
import { DEVICE_DISPLAY, INITIAL_SALINITY } from "@/constants/manual-control";
import { useDeviceControl } from "@/hooks/use-device-control";
import { useFeedingSetting } from "@/hooks/use-feeding-setting";
import { DeviceControl } from "@/lib/api/devices";
import { getSensorTankId, getUserId } from "@/lib/storage";

export default function ManualControlScreen() {
  const router = useRouter();
  const insets = useSafeAreaInsets();

  const [session, setSession] = useState<{
    userId: number;
    tankId: number;
  } | null>(null);

  const [salinity, setSalinity] = useState(INITIAL_SALINITY);

  // 자동제어는 하드웨어 어항(센서 어항) 설정이다. 내 어항이 아니다.
  const devices = useDeviceControl(session);
  const feeding = useFeedingSetting(session);

  useEffect(() => {
    let cancelled = false;

    (async () => {
      const [userId, tankId] = await Promise.all([
        getUserId(),
        getSensorTankId(),
      ]);
      if (cancelled || userId === null || tankId === null) return;

      setSession({ userId, tankId });
    })();

    return () => {
      cancelled = true;
    };
  }, []);

  async function handleToggleDevice(device: DeviceControl, value: boolean) {
    const ok = await devices.setAuto(device.device, value);
    if (!ok) {
      Alert.alert(
        "적용하지 못했어요",
        devices.failed
          ? "장치 상태를 불러오지 못했어요. 화면을 닫았다 다시 열어주세요."
          : "네트워크 상태를 확인하고 다시 시도해주세요.",
      );
    }
  }

  /**
   * 급여 자동제어. 저장된 설정의 `active` 를 켜고 끈다.
   *
   * 시각·급여량이 없으면 켤 수 없다 — `PUT /feeding` 이 전체 교체라 보낼 값이 없고,
   * 임의로 지어내면 사용자가 고른 적 없는 시각에 사료가 나간다.
   */
  async function handleToggleFeeding(value: boolean) {
    const setting = feeding.setting;

    if (value && (setting === null || setting.feedTime === null || setting.amountG === null)) {
      Alert.alert(
        "급여 설정을 먼저 저장해주세요",
        "아래 급여 카드에서 급여량과 시각을 저장하면 자동 급여를 켤 수 있어요.",
      );
      return;
    }

    const ok = await feeding.setActive(value);
    if (!ok) {
      Alert.alert(
        "적용하지 못했어요",
        "네트워크 상태를 확인하고 다시 시도해주세요.",
      );
    }
  }

  function handleSaveSalinity() {
    const value = Number(salinity);
    if (!Number.isFinite(value) || value <= 0) {
      Alert.alert("염도를 확인해주세요", "숫자로 입력해주세요. 예: 1.023");
      return;
    }

    // TODO: 저장 API 가 아직 없다. tank_setting 에 target_salinity_min/max 컬럼은
    //       있지만 이를 노출하는 엔드포인트가 백엔드에 없다(2026-08-04 확인 —
    //       컨트롤러 전체를 훑어도 salinity PUT 이 0건이다).
    Alert.alert("아직 저장할 수 없어요", "염도 설정 API가 준비되면 연결됩니다.");
  }

  const deviceRows = devices.devices ?? [];
  const togglesLocked = session === null || devices.busy || devices.failed;

  return (
    <ScrollView
      style={{ backgroundColor: colors.bg }}
      contentContainerStyle={[styles.screen, { paddingTop: insets.top + 16 }]}
      // 급여량·염도 입력 중 키보드가 떠 있으면 첫 탭이 키보드 닫기에 먹혀
      // "저장이 안 눌린다"가 된다. handled 면 버튼이 첫 탭에 반응한다.
      keyboardShouldPersistTaps="handled"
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

      <Text style={styles.sectionTitle}>자동 제어</Text>

      <View style={styles.card}>
        {deviceRows.map((device, i) => (
          <View key={device.device}>
            {i > 0 && <View style={styles.divider} />}
            <AutoControlBlock
              icon={DEVICE_DISPLAY[device.device].icon}
              label={DEVICE_DISPLAY[device.device].title}
              sub={DEVICE_DISPLAY[device.device].device}
              on={device.autoEnabled}
              disabled={togglesLocked}
              onChange={(value) => handleToggleDevice(device, value)}
            />
          </View>
        ))}

        {deviceRows.length > 0 && <View style={styles.divider} />}

        {/* 급여만 저장되는 곳이 다르다 — 자동제어 축이 아니라 급여 설정의 active 다.
            같은 카드에 두는 이유는 사용자에게는 둘 다 "자동으로 되는 것" 이라서다. */}
        <AutoControlBlock
          icon="restaurant-outline"
          label="급여 자동제어"
          sub="급여기"
          on={feeding.setting?.active ?? false}
          disabled={session === null || feeding.busy || feeding.loadFailed}
          onChange={handleToggleFeeding}
        />
      </View>

      {/* 수온 자동제어의 부제가 "냉각팬" 뿐이라 난방은 어떻게 되는지 묻게 된다.
          히터는 토글 대상이 아니라 펌웨어가 상시 구동한다.

          급여 안내를 여기 두는 이유 — 설정이 없으면 급여 토글을 켤 수 없는데,
          줄 안에는 부제 자리가 하나뿐이라(장치 이름) 설명을 넣을 곳이 없다. */}
      <Text style={styles.autoNote}>
        히터는 항상 켜져 있어요. 급여 자동제어는 아래에서 급여 설정을 저장해야 켤 수 있어요.
      </Text>

      <Text style={styles.sectionTitle}>급여</Text>
      <FeedSection session={session} feeding={feeding} />

      <Text style={styles.sectionTitle}>염도</Text>

      <View style={styles.card}>
        <ControlRow icon="layers-outline" label="염도">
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
      </View>

      <Text style={styles.autoNote}>
        염도는 아직 저장할 수 없어요. 서버에 저장 기능이 준비되면 연결됩니다.
      </Text>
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

  // 카드가 셋(자동 제어 · 급여 · 염도)이라 제목이 없으면 어디까지가 한 덩어리인지
  // 알 수 없다. 홈 화면의 섹션 제목(home.tsx sectionTitle)과 크기를 맞춘다.
  sectionTitle: {
    fontSize: 13,
    fontFamily: "Pretendard-SemiBold",
    color: colors.text,
    marginBottom: 8,
    paddingHorizontal: 4,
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

  // 카드에 붙어 보이도록 위쪽 여백(card 의 marginBottom 12)을 끌어올린다.
  autoNote: {
    fontSize: 11,
    fontFamily: "Pretendard-Medium",
    color: colors.textMuted,
    marginTop: -6,
    marginBottom: 14,
    paddingHorizontal: 4,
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
