import { Ionicons } from "@expo/vector-icons";
import { useRouter } from "expo-router";
import { useEffect, useState } from "react";
import {
  ActivityIndicator,
  Alert,
  ScrollView,
  StyleSheet,
  TouchableOpacity,
  View,
} from "react-native";
import { useSafeAreaInsets } from "react-native-safe-area-context";

import { AutoControlBlock } from "@/components/manual-control/auto-control-block";
import { ControlRow } from "@/components/manual-control/control-row";
import { FeedSection } from "@/components/manual-control/feed-section";
import { NumberInputModal } from "@/components/manual-control/number-input-modal";
import { Text } from "@/components/text";
import { colors } from "@/constants/theme";
import {
  DEVICE_DISPLAY,
  INITIAL_SALINITY,
  SALINITY_SG_MAX,
  SALINITY_SG_MIN,
  parseSalinitySg,
} from "@/constants/manual-control";
import { useDeviceControl } from "@/hooks/use-device-control";
import { useFeedingSetting } from "@/hooks/use-feeding-setting";
import {
  SalinityBaselineState,
  useSalinityBaseline,
} from "@/hooks/use-salinity-baseline";
import { DeviceControl } from "@/lib/api/devices";
import { getSensorTankId, getUserId } from "@/lib/storage";

export default function ManualControlScreen() {
  const router = useRouter();
  const insets = useSafeAreaInsets();

  const [session, setSession] = useState<{
    userId: number;
    tankId: number;
  } | null>(null);

  /** 입력 중인 값(초안). 저장된 값은 `salinityBaseline` 이 들고 있다. */
  const [salinity, setSalinity] = useState(INITIAL_SALINITY);
  const [showSalinityInput, setShowSalinityInput] = useState(false);

  // 자동제어는 하드웨어 어항(센서 어항) 설정이다. 내 어항이 아니다.
  // 🔴 기준 염도도 같다 — 개인 어항에 저장하면 200 이 오고 염도 추정에는 반영되지 않는다.
  const devices = useDeviceControl(session);
  const feeding = useFeedingSetting(session);
  const salinityBaseline = useSalinityBaseline(session);

  // 저장된 기준값을 입력칸에 반영한다.
  //
  // 🔴 의존성이 객체가 아니라 **값**이다. 객체로 두면 조회가 한 번 더 돌 때마다 이 효과가
  //    다시 돌아 입력 중이던 값이 되돌아간다(급여량 입력칸이 같은 이유로 같은 모양이다).
  //
  // 🔴 `null` 이면 건드리지 않는다 — 서버가 "정한 적 없음" 을 null 로 준다.
  //    화면 기본값(1.023)으로 덮으면 사용자가 잰 값과 구분이 사라진다.
  const savedSg = salinityBaseline.baseline?.sg ?? null;

  useEffect(() => {
    if (savedSg !== null) setSalinity(formatSg(savedSg));
  }, [savedSg]);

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

  /**
   * 기준 염도 저장.
   *
   * 이 값은 기기로 나가지 않는다 — 하드웨어에 염도 센서가 없고, 백엔드가 수위에서 염도를
   * 역산할 때 쓰는 출발점이다. 그래서 확인 문구도 "기기에 반영" 이 아니라
   * **"다음 측정부터 새 기준으로 계산된다"** 로 쓴다.
   */
  async function handleSaveSalinity() {
    if (session === null || salinityBaseline.saving) return;

    const value = parseSalinitySg(salinity);
    if (value === null) {
      Alert.alert(
        "염도를 확인해주세요",
        `비중(SG)을 ${SALINITY_SG_MIN} ~ ${SALINITY_SG_MAX} 사이의 숫자로 입력해주세요. 예: 1.023`,
      );
      return;
    }

    const saved = await salinityBaseline.save(value);

    if (saved === null) {
      Alert.alert(
        "저장하지 못했어요",
        "네트워크 상태를 확인하고 다시 시도해주세요.",
      );
      return;
    }

    // 입력칸은 위의 useEffect 가 저장된 값으로 맞춘다 — ppt 왕복 환산 때문에
    // 보낸 값과 마지막 자리가 다를 수 있고, 화면에 남아야 하는 값은 DB 에 있는 값이다.
    Alert.alert(
      "기준 염도를 저장했어요",
      (saved.ppt === null
        ? ""
        : `기준 ${formatSg(saved.sg ?? value)} SG (${saved.ppt.toFixed(2)} ppt)\n\n`) +
        "다음 측정부터 새 기준으로 염도가 계산돼요. 이전 기록은 그대로 둡니다.",
    );
  }

  const deviceRows = devices.devices ?? [];
  const togglesLocked = session === null || devices.busy || devices.failed;

  return (
    <ScrollView
      style={{ backgroundColor: colors.bg }}
      contentContainerStyle={[styles.screen, { paddingTop: insets.top + 16 }]}
      // 예전에는 `keyboardShouldPersistTaps="handled"` 가 있었다. 급여량·염도를 카드
      // 안에서 바로 치던 시절, 키보드가 떠 있으면 첫 탭이 키보드 닫기에 먹혀
      // "저장이 안 눌린다"가 됐기 때문이다. 이제 입력은 전부 시트에서 받아
      // 이 화면에는 키보드가 뜨지 않는다.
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
            {/* 값은 시트에서 친다. 카드 안에서 바로 치면 키보드가 이 줄을 덮는데,
                염도는 화면 맨 아래라 특히 잘 가린다(`NumberInputModal` 주석). */}
            <TouchableOpacity
              style={styles.salinityBox}
              activeOpacity={0.7}
              disabled={salinityBaseline.saving}
              onPress={() => setShowSalinityInput(true)}
            >
              <Text style={styles.salinityValue}>{salinity}</Text>
              <Text style={styles.salinityUnit}>SG</Text>
              <Ionicons name="chevron-forward" size={14} color={colors.textMuted} />
            </TouchableOpacity>

            <TouchableOpacity
              style={[
                styles.rowSaveBtn,
                salinityBaseline.saving && styles.btnLocked,
              ]}
              activeOpacity={0.7}
              disabled={session === null || salinityBaseline.saving}
              onPress={handleSaveSalinity}
            >
              {salinityBaseline.saving ? (
                <ActivityIndicator size="small" color={colors.white} />
              ) : (
                <Text style={styles.rowSaveBtnText}>저장</Text>
              )}
            </TouchableOpacity>
          </View>
        </ControlRow>
      </View>

      <NumberInputModal
        visible={showSalinityInput}
        title="기준 염도"
        hint={`비중(SG) ${SALINITY_SG_MIN} ~ ${SALINITY_SG_MAX}. 비중계로 잰 값을 그대로 입력해주세요.`}
        unit="SG"
        value={salinity}
        // 비중은 소수점이 있어야 한다(1.023). 급여량과 달리 정수 키보드면 칠 수가 없다.
        decimal
        // 서버가 SG 를 소수 다섯 자리까지 돌려준다("1.02456"). 6 이면 그 값이 잘린다.
        maxLength={7}
        validate={(text) =>
          parseSalinitySg(text) === null
            ? `${SALINITY_SG_MIN} ~ ${SALINITY_SG_MAX} 사이의 숫자로 입력해주세요. 예: 1.023`
            : null
        }
        onConfirm={setSalinity}
        onClose={() => setShowSalinityInput(false)}
      />

      <Text style={styles.autoNote}>{describeSalinity(salinityBaseline)}</Text>
    </ScrollView>
  );
}

/**
 * 비중을 입력칸·문구용 문자열로 만든다.
 *
 * 🔴 **반올림하지 않는다.** 서버가 준 값을 그대로 보여준다 — 자리수를 줄이면 화면의 값과
 *    DB 의 값이 갈리고, 그 상태로 다시 저장하면 기준이 조용히 움직인다.
 *
 * 서버는 SG 를 다섯 자리로 채워 보내지만(`1.02300`) JSON 숫자로 파싱되면서 꼬리의 0 이
 * 떨어져 `1.023` 이 된다. 사용자가 비중계에서 읽는 자리수와 같아 그대로 쓸 수 있다.
 * `toFixed` 를 끼워 넣지 마라 — 그게 위의 반올림을 되살린다.
 */
function formatSg(sg: number): string {
  return String(sg);
}

/**
 * 염도 카드 아래 안내 문구.
 *
 * 🔴 "값이 없다"(아직 잰 적 없음)와 "못 받아왔다"(네트워크)를 **섞지 않는다.** 섞으면
 *    통신 실패를 본 사용자가 "기준값이 지워졌다" 고 읽고 다시 입력하게 된다.
 */
function describeSalinity(state: SalinityBaselineState): string {
  if (state.loading) return "기준 염도를 불러오는 중이에요.";

  if (state.loadFailed && state.baseline === null) {
    return "기준 염도를 불러오지 못했어요. 저장은 지금도 할 수 있어요.";
  }

  const ppt = state.baseline?.ppt ?? null;
  if (ppt === null) {
    return "아직 기준 염도가 없어요. 비중계로 잰 값을 저장하면 염도 측정이 시작돼요.";
  }

  // ppt 를 함께 보여주는 이유 — 어종 적정 구간(marine_species)이 ppt 라
  // 사용자가 도감 값과 나란히 비교할 수 있어야 한다.
  return `현재 기준 ${ppt.toFixed(2)} ppt. 저장하면 다음 측정부터 새 기준으로 계산돼요.`;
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
    fontFamily: "Pretendard-Bold",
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

  salinityValue: {
    fontSize: 14,
    fontFamily: "Pretendard-Bold",
    color: colors.text,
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
    // 저장 중 스피너로 바뀌어도 버튼 크기가 흔들리지 않게 고정한다(급여 저장 버튼과 같다).
    minWidth: 58,
    minHeight: 34,
    alignItems: "center",
    justifyContent: "center",
  },

  rowSaveBtnText: {
    fontSize: 13,
    fontFamily: "Pretendard-Bold",
    color: colors.white,
  },

  btnLocked: {
    opacity: 0.5,
  },
});
