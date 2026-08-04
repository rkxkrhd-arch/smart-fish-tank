import { Ionicons } from "@expo/vector-icons";

/**
 * 자동제어 항목.
 *
 * ⚠️ 장치가 아니라 **제어 대상 센서** 단위다.
 *    하드웨어 펌웨어가 받는 설정이 그렇게 되어 있다.
 *
 *      smartfishtank/{aquariumId}/control/config
 *      {"autoControl": {"temperature": true, "ph": true,
 *                       "ammonia": true, "waterLevel": true}}
 *
 *    장치별 토글로 만들면 화면이 지킬 수 없는 약속을 하게 된다.
 */
export type AutoControl = {
  id: "temperature" | "ph" | "ammonia" | "waterLevel";
  icon: keyof typeof Ionicons.glyphMap;
  label: string;
  /** 이 설정이 실제로 움직이는 장치. 사용자에게 무엇이 켜고 꺼지는지 알려준다. */
  devices: string;
};

export const AUTO_CONTROLS: AutoControl[] = [
  {
    id: "temperature",
    icon: "thermometer-outline",
    label: "수온 자동제어",
    devices: "냉각팬",
  },
  {
    id: "ph",
    icon: "flask-outline",
    label: "pH 자동제어",
    devices: "에어펌프",
  },
  {
    id: "ammonia",
    icon: "shield-checkmark-outline",
    label: "암모니아 자동제어",
    devices: "에어펌프",
  },
  {
    id: "waterLevel",
    icon: "water-outline",
    label: "수위 자동제어",
    devices: "물펌프",
  },
];

/**
 * 서버 응답이 오기 전까지 쓰는 값.
 *
 * 전부 꺼짐으로 둔다 — 서버도 설정한 적 없는 어항을 전부 false 로 준다.
 * 켜짐으로 두면 아직 못 받아온 상태가 "켜져 있음"으로 보여 거짓말이 된다.
 */
export const INITIAL_AUTO_STATE: Record<AutoControl["id"], boolean> = {
  temperature: false,
  ph: false,
  ammonia: false,
  waterLevel: false,
};

export const INITIAL_SALINITY = "1.023";
export const INITIAL_FEED_TIME = new Date(2000, 0, 1, 18, 0);
