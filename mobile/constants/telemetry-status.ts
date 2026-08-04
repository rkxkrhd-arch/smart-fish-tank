import {
  AlertStage,
  ALERT_STAGE_STYLE,
  UNKNOWN_STAGE_STYLE,
} from "@/constants/alert-stage";

export type AmmoniaLevel = "SAFE" | "ALERT" | "ALARM" | "TOXIC";

/**
 * 센서값 판정 기준.
 *
 * 알림 단계(AlertStage)와 같은 값을 쓴다.
 * 홈 카드의 "주의"와 알림의 "주의"가 다른 색이면 안 되기 때문이다.
 *
 * ⚠️ 이 표는 백엔드 알림 발송 기준·하드웨어 펌웨어 상수와 셋 다 같아야 한다.
 *    앱은 "정상"인데 서버가 알림을 보내거나, 화면은 "주의"인데
 *    하드웨어가 급여를 잠그는 상황이 생기면 안 된다.
 *
 * ── 근거 ──────────────────────────────────────────────
 * 정상 = 도감(marine_species) 범위. 흰동가리·블루탱 모두 수온 24~26 · pH 7.9~8.3
 * 주의 = 그 바깥 여유폭 이내. 수온 ±1.0 · pH ±0.3
 * 위험 = 여유폭 밖
 *
 * 하드웨어 펌웨어가 이 기준으로 고정돼 있다.
 *   급여 잠금  수온 27.0 이상 (= 도감 상한 26.0 + 여유폭 1.0)
 *   에어펌프   pH 7.9 미만  (= 도감 pH 하한)
 * ──────────────────────────────────────────────────────
 *
 *   수온       23 ─ 24 ─ 26 ─ 27 (℃)
 *             주의 정상 주의        (23 미만·27 이상 위험)
 *
 *   pH        7.6 ─ 7.9 ─ 8.3 ─ 8.6
 *             주의 정상 주의        (7.6 미만·8.6 이상 위험)
 *
 *   암모니아   SAFE · ALERT · ALARM · TOXIC
 *             정상   주의    경고    위험
 *
 * 염도는 서버가 stage를 계산해서 내려준다(수위 접점 2개로 역산, 세 구간).
 * 아래 표는 서버 값이 붙기 전까지 쓰는 임시값이다.
 *
 *   염도       1.021 ─ 1.024 ─ 1.026 ─ 1.028 (SG)
 *             주의    정상    주의
 */

/** 경계값을 오름차순으로 두고, 값이 속한 구간의 단계를 돌려준다. */
function classify(
  value: number,
  band: Band,
): AlertStage {
  if (value >= band.normalMin && value <= band.normalMax) return "NORMAL";
  if (value >= band.warnMin && value <= band.warnMax) return "CAUTION";
  return "DANGER";
}

/**
 * 정상·주의 구간.
 *
 * 백엔드 `ThresholdBand.classify()` 와 **같은 비교식**을 쓴다.
 * 양끝을 포함한다(`min <= v <= max`).
 *
 * ⚠️ 경계값을 뺄셈으로 만들지 않는다. `7.9 - 0.3` 은 부동소수점에서
 *    `7.6000000000000005` 가 되어 7.6 이 주의가 아닌 위험으로 떨어진다.
 *    백엔드는 BigDecimal 이라 정확하므로 여기만 어긋난다. 네 값을 직접 적는다.
 */
type Band = {
  warnMin: number;
  normalMin: number;
  normalMax: number;
  warnMax: number;
};

/** 도감 24.0~26.0, 여유폭 ±1.0 */
const TEMP_BAND: Band = { warnMin: 23, normalMin: 24, normalMax: 26, warnMax: 27 };

/** 도감 7.9~8.3, 여유폭 ±0.3 */
const PH_BAND: Band = { warnMin: 7.6, normalMin: 7.9, normalMax: 8.3, warnMax: 8.6 };

/** 서버가 stage 를 내려주기 전까지 쓰는 임시값. 백엔드에 염도 밴드가 아직 없다. */
const SALINITY_BAND: Band = {
  warnMin: 1.021,
  normalMin: 1.024,
  normalMax: 1.026,
  warnMax: 1.028,
};

/*
 * 🔴 네 함수 모두 `null` 을 받으면 `null` 을 돌려준다.
 *
 * 값을 못 받았을 때 그럴듯한 기본값(25.4℃ · pH 8.1 · SAFE)을 채우면 화면이
 * "정상" 이라고 말한다. 센서가 죽어 있는 동안에도 그렇다 — 위험한 방향의 거짓말이다.
 * 모르는 것은 모른다고 표시한다.
 */

export function getTempStage(value: number | null): AlertStage | null {
  return value === null ? null : classify(value, TEMP_BAND);
}

export function getPhStage(value: number | null): AlertStage | null {
  return value === null ? null : classify(value, PH_BAND);
}

export function getSalinityStage(value: number | null): AlertStage | null {
  return value === null ? null : classify(value, SALINITY_BAND);
}

/** 암모니아만 4단계다. 경고(ALARM)가 따로 있다. */
export function getAmmoniaStage(level: AmmoniaLevel | null): AlertStage | null {
  if (level === null) return null;
  if (level === "SAFE") return "NORMAL";
  if (level === "ALERT") return "CAUTION";
  if (level === "ALARM") return "WARNING";
  return "DANGER";
}

export function stageIconStyle(stage: AlertStage | null): {
  iconBg: string;
  iconColor: string;
} {
  const style = stage === null ? UNKNOWN_STAGE_STYLE : ALERT_STAGE_STYLE[stage];
  return { iconBg: style.tint, iconColor: style.accent };
}
