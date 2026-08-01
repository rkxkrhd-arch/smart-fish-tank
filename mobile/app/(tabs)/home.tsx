import { useEffect } from "react";
import { StyleSheet, View } from "react-native";
import { useSafeAreaInsets } from "react-native-safe-area-context";

import { CameraFeed } from "@/components/camera-feed";
import { Device, DeviceButton } from "@/components/device-button";
import { Header } from "@/components/header";
import { Text } from "@/components/text";
import { WaterCard, WaterParam } from "@/components/water-card";
import { colors, STATUS_STYLE } from "@/constants/theme";
import {
  getAmmoniaStatus,
  getPhStatus,
  getTempStatus,
  statusIconStyle,
} from "@/constants/telemetry-status";
import { useTelemetry } from "@/hooks/use-telemetry";
import { hideSplash } from "@/lib/splash";

// devices: Device[] → 장치 자동 제어 상태 4개 버튼에 쓰는 데이터. 타입은 device-button.tsx에 정의.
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
  useEffect(() => {
    hideSplash();
  }, []);

  const temp = telemetry.data?.temperature ?? 25.4;
  const ph = telemetry.data?.ph ?? 8.1;
  const ammonia = telemetry.data?.ammonia ?? "SAFE";

  const tempStatus = getTempStatus(temp);
  const phStatus = getPhStatus(ph);
  const ammoniaStatus = getAmmoniaStatus(ammonia);

  // 염분(salinity)은 텔레메트리 페이로드에 없는 값이라 아직 실시간 연동 대상이
  // 아니다 — 확인 전까지는 기존 고정값을 그대로 둔다.
  const waterParams: WaterParam[] = [
    {
      id: "temp",
      label: "수온",
      value: temp.toFixed(2),
      unit: "°C",
      status: tempStatus,
      icon: "thermometer-outline",
      ...statusIconStyle(tempStatus),
    },

    {
      id: "ph",
      label: "pH",
      value: ph.toFixed(2),
      unit: "",
      status: phStatus,
      icon: "flask-outline",
      ...statusIconStyle(phStatus),
    },

    {
      id: "nh3",
      label: "암모니아",
      value: ammonia,
      unit: "",
      status: ammoniaStatus,
      icon: "shield-checkmark-outline",
      ...statusIconStyle(ammoniaStatus),
    },

    {
      id: "sal",
      label: "염분",
      value: "1.023",
      unit: "SG",
      status: "danger",
      icon: "layers-outline",
      iconBg: STATUS_STYLE.danger.badgeBg,
      iconColor: STATUS_STYLE.danger.badgeText,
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

      {/* ---------- 장치 자동 제어 상태 ---------- */}
      <Text style={styles.sectionTitle}>장치 자동 제어 상태</Text>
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

  sectionTitle: {
    fontSize: 13,
    fontFamily: "Pretendard-SemiBold",
    color: colors.text,
    marginBottom: 10,
  },

  deviceRow: {
    flexDirection: "row",
    gap: 8,
  },
});
