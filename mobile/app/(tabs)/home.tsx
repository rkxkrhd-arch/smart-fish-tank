import { useFocusEffect } from "expo-router";
import { useCallback, useEffect, useState } from "react";
import { StyleSheet, View } from "react-native";
import { useSafeAreaInsets } from "react-native-safe-area-context";

import { CameraFeed } from "@/components/camera-feed";
import { Device, DeviceButton } from "@/components/device-button";
import { Header } from "@/components/header";
import { Text } from "@/components/text";
import { WaterCard, WaterParam } from "@/components/water-card";
import { colors } from "@/constants/theme";
import { DEVICE_DISPLAY } from "@/constants/manual-control";
import {
  getAmmoniaStage,
  getPhStage,
  getTempStage,
  getSalinityStage,
  stageIconStyle,
} from "@/constants/telemetry-status";
import { useDeviceControl } from "@/hooks/use-device-control";
import { useFeedingSetting } from "@/hooks/use-feeding-setting";
import { useTelemetry } from "@/hooks/use-telemetry";
import { DeviceControl, DeviceType } from "@/lib/api/devices";
import { FeedingSetting } from "@/lib/api/feed";
import { registerPushIfAllowed } from "@/lib/push-registration";
import { markAppEntered } from "@/lib/app-entry";
import { getSensorTankId, getUserId } from "@/lib/storage";

/**
 * 아직 못 받아온 칸. **`OFF` 로 채우지 않는다** — 못 읽은 것과 꺼진 것은 다르고,
 * `OFF` 로 그리면 사용자가 자동제어가 꺼진 줄 알고 수동 제어로 들어간다.
 */
const UNKNOWN_SUB = "—";

/** 수질 카드에서 값을 못 받았을 때. 뱃지의 `UNKNOWN_STAGE_STYLE.label` 과 같은 글자다. */
const UNKNOWN_VALUE = "—";

/** 로딩 중에도 4칸을 유지한다. 칸 수가 변하면 레이아웃이 흔들린다. */
const PLACEHOLDER_ORDER: DeviceType[] = ["COOLING_FAN", "AIR_PUMP", "WATER_PUMP"];

export default function Index() {
  const insets = useSafeAreaInsets();
  const telemetry = useTelemetry();

  const [session, setSession] = useState<{
    userId: number;
    tankId: number;
  } | null>(null);

  const deviceControl = useDeviceControl(session);
  const feeding = useFeedingSetting(session);

  // 이 화면이 그려진 뒤에 스플래시를 내린다. 그래야 중간에 빈 화면이 안 보인다.
  // 알림 탭으로 켜진 경우 이 시점 이후에 알림 화면이 올라간다(lib/app-entry.ts).
  useEffect(() => {
    markAppEntered("home");
  }, []);

  // 알림 권한 요청과 FCM 토큰 등록. 실패해도 홈 화면에는 영향이 없다.
  useEffect(() => {
    registerPushIfAllowed();
  }, []);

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

  // 수동 제어에서 토글을 바꾸고 돌아오면 값이 달라져 있다. 탭으로 돌아올 때마다 다시 읽는다.
  //
  // 🔴 둘 다 불러야 한다. 홈은 탭이라 언마운트되지 않아서, 안 부르는 쪽은 앱을 껐다 켤
  //    때까지 처음 받아온 값에 머문다. 급여기만 안 바뀌던 원인이 이것이었다 —
  //    장치 3칸(/devices)과 급여(/feeding)는 엔드포인트가 다르다.
  useFocusEffect(
    useCallback(() => {
      deviceControl.reload();
      feeding.reload();
    }, [deviceControl.reload, feeding.reload]),
  );
  // 🔴 못 받은 값을 그럴듯한 기본값으로 채우지 않는다.
  //
  //    예전에는 25.4℃ · pH 8.1 · SAFE 를 폴백으로 뒀다. 그러면 MQTT 가 끊겨도 화면이
  //    "정상" 이라고 말한다. 특히 pH 는 페이로드에 필드는 있고 값이 늘 null 로 오는데
  //    (센서가 값을 못 냄 — 2026-08-04 실측) 8.10 이 실측처럼 보이던 상태였다.
  //
  //    ?? null 로 통일하는 이유는 undefined(아직 한 건도 못 받음)와
  //    null(받았는데 값이 비어 있음)을 화면에서 같게 다루기 때문이다. 둘 다 "모른다" 다.
  const temp = telemetry.data?.temperature ?? null;
  const ph = telemetry.data?.ph ?? null;
  const ammonia = telemetry.data?.ammonia ?? null;

  // 염도는 텔레메트리 페이로드에 아예 없다. 센서가 없어 수위로 역산하는 값이고
  // 그 계산은 서버가 한다 — FE 로 내려오는 경로가 아직 없어 **항상** 모른다.
  // 값이 생기면 여기만 바꾸면 나머지(단위·뱃지·아이콘 색)가 따라온다.
  const salinity = null;

  const tempStage = getTempStage(temp);
  const phStage = getPhStage(ph);
  const ammoniaStage = getAmmoniaStage(ammonia);
  const salinityStage = getSalinityStage(salinity);

  const waterParams: WaterParam[] = [
    {
      id: "temp",
      label: "수온",
      value: temp === null ? UNKNOWN_VALUE : temp.toFixed(2),
      // 값이 없으면 단위도 숨긴다 — "— °C" 는 값이 있는 것처럼 읽힌다.
      unit: temp === null ? "" : "°C",
      stage: tempStage,
      icon: "thermometer-outline",
      ...stageIconStyle(tempStage),
    },

    {
      id: "ph",
      label: "pH",
      value: ph === null ? UNKNOWN_VALUE : ph.toFixed(2),
      unit: "",
      stage: phStage,
      icon: "flask-outline",
      ...stageIconStyle(phStage),
    },

    {
      id: "nh3",
      label: "암모니아",
      value: ammonia ?? UNKNOWN_VALUE,
      unit: "",
      stage: ammoniaStage,
      icon: "shield-checkmark-outline",
      ...stageIconStyle(ammoniaStage),
    },

    {
      id: "sal",
      label: "염도",
      // salinity 가 지금은 항상 null 이라 삼항이 죽은 가지가 된다(TS 가 never 로 좁힌다).
      // 값이 생기면 위 수온·pH 와 같은 모양으로 되돌린다.
      value: UNKNOWN_VALUE,
      unit: "",
      stage: salinityStage,
      icon: "layers-outline",
      ...stageIconStyle(salinityStage),
    },
  ];

  // 장치 3칸은 서버가 준다(순서 포함). 급여기는 자동제어 축이 아니라
  // 급여 설정이라 따로 붙인다.
  const deviceButtons: Device[] = [
    ...(deviceControl.devices
      ? deviceControl.devices.map(toDeviceButton)
      : PLACEHOLDER_ORDER.map(toPlaceholderButton)),
    toFeederButton(feeding.setting),
  ];

  return (
    <View style={[styles.screen, { paddingTop: insets.top + 16 }]}>
      {/* ---------- 헤더 ---------- */}
      <Header />

      {/* ---------- 카메라 ---------- */}
      <CameraFeed />

      {/* ---------- 수질 카드 그리드 (2열) ---------- */}
      <View style={styles.grid}>
        {waterParams.map((p) => (
          <WaterCard key={p.id} item={p} />
        ))}
      </View>

      {/* ---------- 자동 제어 ---------- */}
      <View style={styles.sectionRow}>
        <Text style={styles.sectionTitle}>자동 제어</Text>
        <Text style={styles.sectionHint}>더보기 › 수동 제어에서 켜고 끌 수 있어요</Text>
      </View>
      <View style={styles.deviceRow}>
        {deviceButtons.map((d) => (
          <DeviceButton key={d.id} item={d} />
        ))}
      </View>
    </View>
  );
}

/**
 * 장치 한 칸을 홈 카드로 옮긴다.
 *
 * **보여주는 값은 자동제어 토글이다** — 수동 제어 화면의 스위치와 같은 값이라
 * 두 화면이 항상 같은 말을 한다. 실제 전원(`power`)은 쓰지 않는다.
 */
function toDeviceButton(device: DeviceControl): Device {
  const display = DEVICE_DISPLAY[device.device];

  return {
    id: device.device,
    label: display.device,
    icon: display.icon,
    on: device.autoEnabled,
    sub: device.autoEnabled ? "ON" : "OFF",
  };
}

/** 아직 못 받아온 칸. 자리만 잡아 4칸 배치를 유지한다. */
function toPlaceholderButton(type: DeviceType): Device {
  const display = DEVICE_DISPLAY[type];

  return {
    id: type,
    label: display.device,
    icon: display.icon,
    on: false,
    sub: UNKNOWN_SUB,
  };
}

/** 급여기 칸. 자동제어 축이 아니라 급여 설정의 `active` 가 토글값이다. */
function toFeederButton(setting: FeedingSetting | null): Device {
  const base = { id: "FEEDER", label: "급여기", icon: "restaurant-outline" } as const;

  if (setting === null) return { ...base, on: false, sub: UNKNOWN_SUB };

  return { ...base, on: setting.active, sub: setting.active ? "ON" : "OFF" };
}

const styles = StyleSheet.create({
  screen: {
    flex: 1,
    backgroundColor: colors.bg,
    paddingHorizontal: 16,
    paddingBottom: 16,
  },

  grid: {
    flexDirection: "row",
    flexWrap: "wrap",
    gap: 8,
    marginBottom: 10,
  },

  sectionRow: {
    flexDirection: "row",
    alignItems: "baseline",
    justifyContent: "space-between",
    marginBottom: 10,
  },

  sectionTitle: {
    fontSize: 13,
    fontFamily: "Pretendard-SemiBold",
    color: colors.text,
  },

  sectionHint: {
    fontSize: 11,
    fontFamily: "Pretendard-Medium",
    color: colors.textMuted,
  },

  deviceRow: {
    flexDirection: "row",
    gap: 8,
  },
});
