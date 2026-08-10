import { Ionicons } from "@expo/vector-icons";

import { DeviceType } from "@/lib/api/devices";

/**
 * 수동 제어 화면의 화면값들.
 *
 * ⚠️ **자동제어 항목 목록은 여기 없다.** 예전에는 `AUTO_CONTROLS` 배열이 "어떤 줄이 있고
 *    어떤 장치를 움직이는가" 를 들고 있었는데, 그 매핑(센서 축 ↔ 장치)의 정본은 펌웨어이고
 *    이제 `GET /tanks/{id}/devices` 가 줄·이름·상태를 통째로 내려준다.
 *    화면이 목록을 또 가지면 서버가 장치를 하나 늘렸을 때 조용히 빠진다.
 *
 *    여기 남은 것은 서버가 줄 수 없는 것뿐이다 — 아이콘과 입력 기본값·검증 규칙.
 */

/**
 * 자동제어 줄의 화면 문구와 아이콘.
 *
 * <h2>왜 서버 `label` 을 그대로 안 쓰나</h2>
 *
 * 서버는 장치 이름 하나만 준다("냉각팬"). 그런데 화면은 **제목이 센서 축**이고
 * ("수온 자동제어") 장치 이름은 그 아래 부제다 — 사용자가 무엇을 켜는지와
 * 무엇이 움직이는지를 같이 봐야 하기 때문이다.
 *
 * 🔴 `WATER_PUMP` 는 서버 `label` 이 "물펌프" 지만 화면에는 **"워터펌프"** 로 쓴다.
 *    앱 전체에서 그 이름으로 통일하기로 했다(2026-08-04 결정).
 *
 * 🔴 `DeviceType` 이 늘어나면 여기도 늘려야 한다. `Record` 라서 빠뜨리면 컴파일이 막는다.
 */
export const DEVICE_DISPLAY: Record<
  DeviceType,
  { icon: keyof typeof Ionicons.glyphMap; title: string; device: string }
> = {
  COOLING_FAN: { icon: "snow-outline", title: "수온 자동제어", device: "냉각팬" },
  AIR_PUMP: { icon: "sync-outline", title: "pH · 암모니아 자동제어", device: "에어펌프" },
  WATER_PUMP: { icon: "water-outline", title: "수위 자동제어", device: "워터펌프" },
};

/**
 * 염도 입력칸 기본값(비중). **서버에 기준값이 없을 때만** 보이는 값이다.
 *
 * 서버는 정한 적 없는 어항에 `sg: null` 을 준다 — 기본값을 지어내지 않는다.
 * 그래야 "사용자가 잰 값" 과 "우리가 채운 값" 이 구분된다.
 */
export const INITIAL_SALINITY = "1.023";

/**
 * 기준 염도(비중) 허용 범위. **백엔드 검증과 같은 규칙**이다
 * (`SalinityBaselineUpdateRequest` — `@DecimalMin("1.0")`, `@DecimalMax("1.1")`,
 * 온보딩 입력 `OnboardingCreateRequest.salinity` 도 같은 범위다).
 *
 * 화면에서만 통하는 더 좁은/넓은 규칙을 새로 만들지 않는다 — 한쪽만 고쳐지는 날이 오면
 * 화면은 통과시켰는데 서버가 400 을 주는 상태가 된다.
 */
export const SALINITY_SG_MIN = 1.0;
export const SALINITY_SG_MAX = 1.1;

/**
 * 입력칸의 문자열을 비중으로 바꾼다. 규칙에 맞지 않으면 `null`.
 *
 * 소수 다섯 자리까지만 받는 이유는 서버가 SG 를 그 자리수로 돌려주기 때문이다
 * (`SalinityUnits.SG_SCALE`). 더 넣어도 ppt(`DECIMAL(10,4)`)로 저장되면서 잘리는데,
 * 그러면 입력한 값과 화면에 남는 값이 조용히 달라진다.
 */
export function parseSalinitySg(text: string): number | null {
  const trimmed = text.trim();
  if (!/^\d(\.\d{1,5})?$/.test(trimmed)) return null;

  const value = Number(trimmed);
  if (value < SALINITY_SG_MIN || value > SALINITY_SG_MAX) return null;

  return value;
}

/**
 * 급여 시각 기본값. **서버가 설정을 안 준 경우에만** 화면에 보이는 값이다.
 *
 * 서버는 설정한 적 없는 어항에 `feedTime: null` 을 준다 — 기본값을 지어내지 않는다.
 * 그래야 "사용자가 정한 18:00" 과 "우리가 채운 18:00" 이 구분된다.
 */
export const INITIAL_FEED_TIME = new Date(2000, 0, 1, 18, 0);

/**
 * 급여량 기본값(개수). **서버가 설정을 안 준 경우에만** 화면에 보이는 값이다.
 *
 * 🔴 근거가 있는 값이 아니라 **임의값**이다. 하드웨어 실측이 나오면 바꾼다.
 */
export const INITIAL_FEED_AMOUNT = "1";

/**
 * 급여량 허용 범위(개수).
 *
 * <h2>🔴 화면은 개수, 전송은 `amountG` 필드 그대로다</h2>
 *
 * 앱은 사용자가 친 **개수를 환산 없이** 그대로 `amountG` 로 보낸다. 그 숫자를 어떻게
 * 해석할지는 기기 몫이다(2026-08-06 결정). 그래서 백엔드·펌웨어의 이름은 여전히 그램
 * 기준이다 — `feed_amount_g DECIMAL(6,2)`, MQTT `targetGrams`,
 * 펌웨어의 `gramsPerSecond` 보정값. **이름만 보고 여기에 그램 환산을 넣지 마라.**
 *
 * 범위는 **백엔드 검증 안쪽**으로 잡는다
 * (`FeedingSettingUpdateRequest` — `@DecimalMin("0.01")`, `@Digits(integer=4, fraction=2)`).
 * 정수 1 ~ 9999 는 그 규칙을 그대로 통과한다 — 화면에서만 통하는 규칙을 새로 만들면
 * 화면은 통과시켰는데 서버가 400 을 주는 상태가 된다.
 */
export const FEED_AMOUNT_MIN = 1;
export const FEED_AMOUNT_MAX = 9999;

/**
 * 입력칸의 문자열을 급여량(개수)으로 바꾼다. 규칙에 맞지 않으면 `null`.
 *
 * 🔴 **소수점을 받지 않는다.** 세는 단위라 "0.5개" 가 성립하지 않는다. 키보드가
 * `decimal-pad` 면 점이 찍히므로 입력칸 쪽도 `number-pad` 여야 짝이 맞는다
 * (`feed-section.tsx` 의 `keyboardType`).
 */
export function parseFeedAmount(text: string): number | null {
  const trimmed = text.trim();
  if (!/^\d{1,4}$/.test(trimmed)) return null;

  const value = Number(trimmed);
  if (value < FEED_AMOUNT_MIN || value > FEED_AMOUNT_MAX) return null;

  return value;
}
