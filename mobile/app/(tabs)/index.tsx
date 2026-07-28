import { StyleSheet, View } from "react-native";
import { useSafeAreaInsets } from "react-native-safe-area-context";

import { Device, DeviceButton } from "@/components/device-button";
import { Header } from "@/components/header";
import { Text } from "@/components/text";
import { WaterCard, WaterParam } from "@/components/water-card";
import { colors, STATUS_STYLE } from "@/constants/theme";

const waterParams: WaterParam[] = [
  {
    id: "temp",
    label: "수온",
    value: "25.4",
    unit: "°C",
    status: "normal",
    icon: "thermometer-outline",
    iconBg: colors.onTint,
    iconColor: colors.onIcon,
  },

  {
    id: "ph",
    label: "pH",
    value: "8.1",
    unit: "",
    status: "normal",
    icon: "flask-outline",
    iconBg: colors.onTint,
    iconColor: colors.onIcon,
  },

  {
    id: "nh3",
    label: "암모니아",
    value: "SAFE",
    unit: "",
    status: "normal",
    icon: "shield-checkmark-outline",
    iconBg: colors.onTint,
    iconColor: colors.onIcon,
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

// devices: Device[] → 장치 상태 4개 버튼에 쓰는 데이터. 타입은 device-button.tsx에 정의.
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
    sub: "18:00",
  },
];

export default function Index() {
  const insets = useSafeAreaInsets();

  return (
    <View style={[styles.screen, { paddingTop: insets.top + 16 }]}>
      {/* ---------- 헤더 ---------- */}
      <Header />

      {/* ---------- 카메라 ---------- */}
      <View style={styles.cameraThumb}>
        <View style={styles.liveBadge}>
          <View style={styles.liveDot} />
          <Text style={styles.liveBadgeText}>LIVE</Text>
        </View>
      </View>

      {/* ---------- 수질 카드 그리드 (2열) ---------- */}
      <View style={styles.grid}>
        {waterParams.map((p) => (
          <WaterCard key={p.id} item={p} />
        ))}
      </View>

      {/* ---------- 장치 상태 ---------- */}
      <Text style={styles.sectionTitle}>장치 상태</Text>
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

  cameraThumb: {
    flex: 1,
    minHeight: 140,
    borderRadius: 16,
    backgroundColor: colors.black,
    marginBottom: 10,
  },

  liveBadge: {
    position: "absolute",
    top: 10,
    left: 10,
    flexDirection: "row",
    alignItems: "center",
    gap: 4,
    backgroundColor: colors.live,
    borderRadius: 16,
    paddingHorizontal: 8,
    paddingVertical: 3,
  },

  liveDot: {
    width: 6,
    height: 6,
    borderRadius: 3,
    backgroundColor: colors.liveDot,
  },

  liveBadgeText: {
    fontSize: 10,
    fontFamily: "Pretendard-Bold",
    color: colors.white,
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
