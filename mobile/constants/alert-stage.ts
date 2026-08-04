import { Ionicons } from "@expo/vector-icons";

/**
 * 알림 단계. 서버가 payload의 data.stage 로 보내는 값과 같다.
 *
 * ⚠️ WARNING은 "경고"다. "주의"가 아니다.
 *    주의는 CAUTION이다. 흔한 착각이라 적어둔다.
 *
 * 4단계인 이유는 암모니아 때문이다. 나머지 항목은 경고 단계를 쓰지 않는다.
 * 홈 센서 카드와 알림이 이 표 하나를 공유한다.
 */
export type AlertStage = "NORMAL" | "CAUTION" | "WARNING" | "DANGER";

/** 서버가 보내는 알림 종류. 모르는 값이 와도 앱이 깨지지 않게 처리한다. */
export type AlertType =
  | "TEMPERATURE"
  | "SALINITY"
  | "PH"
  | "AMMONIA"
  | "WATER_LEVEL"
  | "FEEDING"
  | "BEHAVIOR"
  | "SENSOR_FAULT"
  | "DEVICE_OFFLINE";

type StageStyle = {
  /** 아이콘 뒤 배경, 카드 테두리 */
  tint: string;
  /** 아이콘·강조 텍스트 */
  accent: string;
  label: string;
};

/**
 * 단계별 색.
 *
 * 홈 센서 카드 · 알림 · 합사 결과가 이 표 하나를 공유한다.
 * 같은 상태가 화면마다 다른 색으로 보이면 안 되기 때문이다.
 */
export const ALERT_STAGE_STYLE: Record<AlertStage, StageStyle> = {
  NORMAL: { tint: "#e0f7e8", accent: "#22c55e", label: "정상" },
  CAUTION: { tint: "#fff0db", accent: "#a2610d", label: "주의" },
  WARNING: { tint: "#ffe4cc", accent: "#c2410c", label: "경고" },
  DANGER: { tint: "#ffe7e7", accent: "#b00c0c", label: "위험" },
};

/** 종류별 아이콘. 알림 목록·상세에서 쓴다. */
export const ALERT_TYPE_ICON: Record<AlertType, keyof typeof Ionicons.glyphMap> = {
  TEMPERATURE: "thermometer-outline",
  SALINITY: "layers-outline",
  PH: "flask-outline",
  AMMONIA: "shield-checkmark-outline",
  WATER_LEVEL: "water-outline",
  FEEDING: "restaurant-outline",
  BEHAVIOR: "pulse-outline",
  SENSOR_FAULT: "alert-circle-outline",
  DEVICE_OFFLINE: "cloud-offline-outline",
};

/** 종류별 한글 이름. 알림 화면 상단 필터 탭에 쓴다. */
export const ALERT_TYPE_LABEL: Record<AlertType, string> = {
  TEMPERATURE: "수온",
  SALINITY: "염분",
  PH: "pH",
  AMMONIA: "암모니아",
  WATER_LEVEL: "수위",
  FEEDING: "급여",
  BEHAVIOR: "AI 행동",
  SENSOR_FAULT: "센서 고장",
  DEVICE_OFFLINE: "연결 끊김",
};

/**
 * 필터 탭에 노출할 종류.
 *
 * 센서 고장·연결 끊김은 뺐다 — 사용자가 골라서 보는 항목이 아니고,
 * 탭이 늘어나면 자주 쓰는 수온·pH 가 화면 밖으로 밀린다. "전체" 에는 나온다.
 */
export const ALERT_FILTER_TYPES: AlertType[] = [
  "TEMPERATURE",
  "PH",
  "AMMONIA",
  "SALINITY",
  "WATER_LEVEL",
  "FEEDING",
  "BEHAVIOR",
];

const FALLBACK_ICON: keyof typeof Ionicons.glyphMap = "notifications-outline";

/**
 * 모르는 단계·종류가 와도 화면이 깨지지 않게 한다.
 *
 * 서버에 알림 종류가 추가되면 앱을 다시 배포하기 전까지 모르는 값이 온다.
 * 그때 빈 화면이나 크래시 대신 기본 아이콘과 주의 색으로 보여준다.
 */
export function stageStyle(stage: string | undefined): StageStyle {
  return ALERT_STAGE_STYLE[stage as AlertStage] ?? ALERT_STAGE_STYLE.CAUTION;
}

export function typeIcon(type: string | undefined): keyof typeof Ionicons.glyphMap {
  return ALERT_TYPE_ICON[type as AlertType] ?? FALLBACK_ICON;
}
