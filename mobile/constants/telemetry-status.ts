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
 * 🔴 염도는 여기 없다. **서버가 stage 를 계산해서 내려준다**(`GET /sensors/latest`).
 *
 *    등급의 출처가 다르기 때문이다 — 수온·pH 는 도감 범위 ± 여유폭이지만 염도는
 *    수위 접점 두 개가 만드는 물리 등급이다(백엔드 `TankLevelState`). 도감으로 재면
 *    수위 "주의" 구간의 염도가 "위험" 으로 나와, 같은 순간에 화면과 푸시가 다른 말을 한다.
 *
 *    예전에는 여기에 SG 밴드(1.021~1.028)가 임시로 있었다. 서버 값이 붙으면서 지웠다 —
 *    남겨두면 누군가 다시 그걸로 재고, 그 순간 임계값이 두 벌이 된다.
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

/*
 * 🔴 세 함수 모두 `null` 을 받으면 `null` 을 돌려준다.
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

/** 암모니아만 4단계다. 경고(ALARM)가 따로 있다. */
export function getAmmoniaStage(level: AmmoniaLevel | null): AlertStage | null {
  if (level === null) return null;
  if (level === "SAFE") return "NORMAL";
  if (level === "ALERT") return "CAUTION";
  if (level === "ALARM") return "WARNING";
  return "DANGER";
}

/**
 * 등급 → 화면 색 한 쌍.
 *
 * 홈 카드는 이 두 색만 쓴다 — 연한 `tint` 는 아이콘 뒤 배경, 진한 `accent` 는
 * 아이콘·라벨 글자·카드 테두리에 함께 쓴다. 한 칸 안에서 색이 갈리지 않게
 * **한 번만 조회해서 나눠 쓴다**.
 *
 * 🔴 **모르는 값이 와도 죽지 않는다.** 예전에는 `ALERT_STAGE_STYLE[stage]` 결과를 그대로
 *    썼는데, 서버가 우리가 모르는 등급을 하나 추가하거나 필드를 빼면 `undefined` 가 나와
 *    `style.tint` 에서 **홈 화면 전체가 하얗게 죽었다.** 배지 색 하나 때문에 화면을
 *    잃을 이유가 없다 — 모르면 "모름" 스타일로 떨어뜨린다.
 *
 * @param stage `null`·`undefined`·모르는 문자열이면 전부 "모름" 으로 본다
 */
export function stageColors(stage: AlertStage | null | undefined): {
  stageTint: string;
  stageAccent: string;
} {
  const style = (stage != null && ALERT_STAGE_STYLE[stage]) || UNKNOWN_STAGE_STYLE;
  return { stageTint: style.tint, stageAccent: style.accent };
}
