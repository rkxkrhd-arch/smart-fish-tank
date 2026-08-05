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

/**
 * 값이 없을 때 쓰는 표시.
 *
 * 🔴 **{@link ALERT_STAGE_STYLE} 에 넣지 않는다.** 이건 단계가 아니라 "모른다" 다.
 *    표에 끼워 넣으면 서버가 보내는 stage 값과 섞여, 서버가 보낸 적 없는 단계를
 *    보낸 것처럼 읽히게 된다.
 *
 * 색은 theme 의 offTint·offIcon 과 같다. 이 파일이 다른 단계도 리터럴로 두고 있어 맞춘다.
 */
export const UNKNOWN_STAGE_STYLE: StageStyle = {
  tint: "#f2f2f4",
  accent: "#9b9b9c",
  label: "—",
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
  SALINITY: "염도",
  PH: "pH",
  AMMONIA: "암모니아",
  WATER_LEVEL: "수위",
  FEEDING: "급여",
  BEHAVIOR: "AI 활동량",
  SENSOR_FAULT: "센서 고장",
  DEVICE_OFFLINE: "연결 끊김",
};

/**
 * 필터 탭에 노출할 종류.
 *
 * 센서 고장·연결 끊김은 뺐다 — 사용자가 골라서 보는 항목이 아니고,
 * 탭이 늘어나면 자주 쓰는 수온·pH 가 화면 밖으로 밀린다. "전체" 에는 나온다.
 *
 * <h2>🔴 수위도 뺐다 (S15P11E205-271 · 사용자 결정 2026-08-05)</h2>
 *
 * 수위 알림을 더 이상 만들지 않는다. 수위와 염도는 **같은 사건의 원인과 결과**라
 * (염도가 수위에서 역산한 파생값이다) 물이 한 번 줄 때마다 알림이 두 개 나갔고,
 * 사용자에게는 같은 말을 두 번 하는 것이었다. 조치의 근거인 **염도만 남겼다**
 * (백엔드 `AlertPipeline.notifiable`).
 *
 * 새 알림이 안 생기는데 탭을 두면 **눌러도 늘 비어 있는 탭**이 된다.
 *
 * ⚠️ `WATER_LEVEL` 을 {@link ALERT_TYPE_LABEL}·{@link ALERT_TYPE_ICON} 에서는 지우지 않았다.
 *    이 결정 **이전에 쌓인 행이 DB 에 남아 있고** 그건 "전체" 탭에 계속 보인다.
 *    라벨을 지우면 그 행들이 이름 없이 기본 아이콘으로 뜬다 — 센서 고장·연결 끊김을
 *    탭에서만 뺀 것과 같은 처리다.
 */
export const ALERT_FILTER_TYPES: AlertType[] = [
  "TEMPERATURE",
  "PH",
  "AMMONIA",
  "SALINITY",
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
