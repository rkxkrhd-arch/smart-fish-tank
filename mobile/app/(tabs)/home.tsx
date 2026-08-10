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
  stageColors,
} from "@/constants/telemetry-status";
import { useDeviceControl } from "@/hooks/use-device-control";
import { useFeedingSetting } from "@/hooks/use-feeding-setting";
import { useSensorLatest } from "@/hooks/use-sensor-latest";
import { useTelemetry } from "@/hooks/use-telemetry";
import { DeviceControl, DeviceType } from "@/lib/api/devices";
import { FeedingSetting } from "@/lib/api/feed";
import { pickSensor } from "@/lib/api/sensors";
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

  // 염도는 MQTT 페이로드에 없다 — 서버가 수위 접점 두 개로 역산하는 파생값이라
  // REST 로 받아야 한다. MQTT 는 "새 값이 나왔다" 는 신호로만 쓴다(5초 주기).
  //
  // 🔴 여기서 염도를 직접 계산하지 마라. 접점 높이·기준 염도·판정 임계값이 전부
  //    서버에 있고, 한 벌 더 만들면 화면과 푸시가 서로 다른 등급을 말한다.
  const sensors = useSensorLatest(session, telemetry.data?.measuredAt ?? null);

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

  // 염도. 서버가 산출한 값과 등급을 **그대로** 쓴다.
  //
  // 🔴 화면 단위는 SG 다(`sg`), ppt(`value`)가 아니다. 사용자가 비중계로 읽고 온보딩·
  //    수동 제어에 입력하는 값이 SG 라서, ppt 로 보여주면 자기가 넣은 1.023 과 화면의
  //    30.56 이 따로 논다. 환산은 서버가 한다 — 여기서 다시 구현하면 앵커가 두 벌이 된다.
  //
  // 🔴 stage 도 앱에서 다시 재지 않는다. 염도 등급은 도감 범위가 아니라 수위 접점
  //    조합에서 나오는데(TankLevelState), 도감으로 재면 수위 "주의" 구간의 염도가
  //    "위험" 으로 나온다 — 같은 순간에 화면과 푸시가 다른 말을 하게 된다.
  //
  // stale 이면 값을 버린다. telemetry 가 retain=true 라 Pico 가 꺼져 있어도
  // 브로커에 남은 옛 값이 재배달되는데, 그걸 현재값으로 그리면 죽은 어항이 정상으로 보인다.
  // 🔴 `?? null` 이 없으면 화면이 죽는다. 위 수온·pH 와 같은 규율이고 이유도 같다 —
  //    서버가 필드를 안 준 경우(`undefined`)와 값이 비어 있는 경우(`null`)를 화면에서
  //    같게 다뤄야 한다. `sg` 는 나중에 추가된 필드라 옛 서버에는 아예 없고,
  //    `=== null` 로만 검사하면 `undefined` 가 그대로 통과해 `.toFixed()` 에서 터진다.
  const salinityRow = pickSensor(sensors.latest, "SALINITY");
  const salinityFresh = salinityRow !== null && !salinityRow.stale;
  const salinity = salinityFresh ? salinityRow.sg ?? null : null;
  const salinityStage = salinityFresh ? salinityRow.stage ?? null : null;

  const tempStage = getTempStage(temp);
  const phStage = getPhStage(ph);
  const ammoniaStage = getAmmoniaStage(ammonia);

  const waterParams: WaterParam[] = [
    {
      id: "temp",
      label: "수온",
      value: temp === null ? UNKNOWN_VALUE : temp.toFixed(2),
      // 값이 없으면 단위도 숨긴다 — "— °C" 는 값이 있는 것처럼 읽힌다.
      unit: temp === null ? "" : "°C",
      stage: tempStage,
      icon: "thermometer-outline",
      ...stageColors(tempStage),
    },

    {
      id: "ph",
      label: "pH",
      value: ph === null ? UNKNOWN_VALUE : ph.toFixed(2),
      unit: "",
      stage: phStage,
      icon: "flask-outline",
      ...stageColors(phStage),
    },

    {
      id: "nh3",
      label: "암모니아",
      value: ammonia ?? UNKNOWN_VALUE,
      unit: "",
      stage: ammoniaStage,
      icon: "shield-checkmark-outline",
      ...stageColors(ammoniaStage),
    },

    {
      id: "sal",
      label: "염도",
      // 소수 셋으로 자른다. 비중계 눈금이 그 자리수이고(1.023) 사용자가 입력하는 값과
      // 같은 모양이라 비교가 된다. 서버는 다섯째 자리까지 주지만 그건 ppt 왕복 환산의
      // 부산물이라 표시에는 거짓 정밀도다.
      value: salinity === null ? UNKNOWN_VALUE : salinity.toFixed(3),
      // 값이 없으면 단위도 숨긴다 — "— SG" 는 값이 있는 것처럼 읽힌다.
      unit: salinity === null ? "" : "SG",
      stage: salinityStage,
      icon: "layers-outline",
      ...stageColors(salinityStage),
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

  // 안내 문구를 제목보다 아래로 떨어뜨린다. baseline 정렬이면 두 글자가 같은 선에
  // 놓여 제목과 같은 위계로 읽힌다 — 아래쪽 정렬로 바꾸고 음수 여백으로 더 내린다.
  sectionRow: {
    flexDirection: "row",
    alignItems: "flex-end",
    justifyContent: "space-between",
    marginBottom: 10,
  },

  sectionTitle: {
    fontSize: 13,
    fontFamily: "Pretendard-Bold",
    color: colors.text,
  },

  sectionHint: {
    fontSize: 11,
    fontFamily: "Pretendard-Medium",
    color: colors.textMuted,
    marginBottom: -3,
  },

  deviceRow: {
    flexDirection: "row",
    gap: 8,
  },
});
