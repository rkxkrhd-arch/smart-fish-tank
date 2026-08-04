import { useEffect } from "react";
import { StyleSheet, View } from "react-native";
import { useSafeAreaInsets } from "react-native-safe-area-context";

import { CameraFeed } from "@/components/camera-feed";
import { Device, DeviceButton } from "@/components/device-button";
import { Header } from "@/components/header";
import { Text } from "@/components/text";
import { WaterCard, WaterParam } from "@/components/water-card";
import { colors } from "@/constants/theme";
import {
  getAmmoniaStage,
  getPhStage,
  getTempStage,
  getSalinityStage,
  stageIconStyle,
} from "@/constants/telemetry-status";
import { useTelemetry } from "@/hooks/use-telemetry";
import { registerPushIfAllowed } from "@/lib/push-registration";
import { markAppEntered } from "@/lib/app-entry";

// 자동 제어.
// ⚠️ 하드코딩이다. 액추에이터 상태 토픽이 브로커 ACL에 없어 아직 실제 값을 받을 수 없다.
const devices: Device[] = [
  {
    id: "heater",
    label: "히터",
    icon: "flame-outline",
    on: true,
    sub: "ON",
  },

  {
    id: "fan",
    label: "냉각팬",
    icon: "snow-outline",
    on: false,
    sub: "OFF",
  },

  {
    id: "pump",
    label: "에어펌프",
    icon: "sync-outline",
    on: true,
    sub: "ON",
  },

  {
    id: "feeder",
    label: "급여기",
    icon: "restaurant-outline",
    on: true,
    sub: "ON",
  },
];

export default function Index() {
  const insets = useSafeAreaInsets();
  const telemetry = useTelemetry();

  // 이 화면이 그려진 뒤에 스플래시를 내린다. 그래야 중간에 빈 화면이 안 보인다.
  // 알림 탭으로 켜진 경우 이 시점 이후에 알림 화면이 올라간다(lib/app-entry.ts).
  useEffect(() => {
    markAppEntered("home");
  }, []);

  // 알림 권한 요청과 FCM 토큰 등록. 실패해도 홈 화면에는 영향이 없다.
  useEffect(() => {
    registerPushIfAllowed();
  }, []);
  const temp = telemetry.data?.temperature ?? 25.4;
  const ph = telemetry.data?.ph ?? 8.1;
  const ammonia = telemetry.data?.ammonia ?? "SAFE";

  const tempStage = getTempStage(temp);
  const phStage = getPhStage(ph);
  const ammoniaStage = getAmmoniaStage(ammonia);

  // 염분은 텔레메트리 페이로드에 없다. 센서가 없어 수위로 역산하는 값이라
  // 백엔드가 내려주기 전까지는 고정값을 표시한다.
  const salinity = 1.023;
  const salinityStage = getSalinityStage(salinity);

  const waterParams: WaterParam[] = [
    {
      id: "temp",
      label: "수온",
      value: temp.toFixed(2),
      unit: "°C",
      stage: tempStage,
      icon: "thermometer-outline",
      ...stageIconStyle(tempStage),
    },

    {
      id: "ph",
      label: "pH",
      value: ph.toFixed(2),
      unit: "",
      stage: phStage,
      icon: "flask-outline",
      ...stageIconStyle(phStage),
    },

    {
      id: "nh3",
      label: "암모니아",
      value: ammonia,
      unit: "",
      stage: ammoniaStage,
      icon: "shield-checkmark-outline",
      ...stageIconStyle(ammoniaStage),
    },

    {
      id: "sal",
      label: "염분",
      value: salinity.toFixed(3),
      unit: "SG",
      stage: salinityStage,
      icon: "layers-outline",
      ...stageIconStyle(salinityStage),
    },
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
        {devices.map((d) => (
          <DeviceButton key={d.id} item={d} />
        ))}
      </View>
    </View>
  );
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
