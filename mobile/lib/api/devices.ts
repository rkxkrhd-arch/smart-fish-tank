import { apiGet, apiPut } from "@/lib/api-client";

/**
 * 장치 제어 — 자동제어 토글과 실제 전원을 **한 응답으로** 받는다.
 *
 * 이 API 가 따로 있는 이유는 짝짓기를 서버가 하기 위해서다. FE 가
 * `GET /settings`(센서 축)와 `GET /actuators`(전원)를 각각 부르고 맞추면
 * "수온 자동제어 = 냉각팬" 같은 매핑이 화면에 생긴다. 그 매핑의 정본은
 * 펌웨어(`auto_control.py`)라서 백엔드가 소유해야 한다.
 *
 * 🔴 **autoEnabled 와 power 는 다른 값이다. 한 스위치로 합치지 마라.**
 *
 *     autoEnabled  "조건이 되면 켜라" 는 규칙이 켜져 있나   ← 사용자가 정한다
 *     power        지금 실제로 전기가 나가고 있나            ← 수온·pH 가 정한다
 *
 * `autoEnabled=true` 인데 `power=OFF` 는 **정상**이다 — 냉각팬은 수온이
 * 26.2℃(펌웨어 상수)를 넘어야 돈다. 합쳐서 보여주면 "켰는데 왜 안 돌아?" 가 된다.
 */

/** 서버가 주는 장치 3종. 히터·급여기는 여기 없다(아래 주석 참고). */
export type DeviceType = "COOLING_FAN" | "AIR_PUMP" | "WATER_PUMP";

/** `UNKNOWN` 은 아직 상태를 한 번도 받은 적 없다는 뜻이다. `OFF` 와 다르다. */
export type DevicePower = "ON" | "OFF" | "UNKNOWN";

export type DeviceControl = {
  device: DeviceType;
  /** 화면에 그대로 쓰는 한글 이름. 서버가 준다 — FE 가 문자열을 또 갖지 않는다. */
  label: string;
  autoEnabled: boolean;
  power: DevicePower;
  /**
   * `power` 가 마지막으로 갱신된 시각. `null` 이면 수신 이력이 없다.
   *
   * ⚠️ **타임존 표기가 없는 UTC 문자열**이다(`"2026-08-03T11:53:32.874"`).
   *    `new Date()` 에 그대로 넣으면 로컬 시간으로 읽혀 한국에서 9시간 어긋난다.
   *    쓸 일이 생기면 `Z` 를 붙여 파싱할 것.
   *
   * 지금 화면은 이 값을 쓰지 않는다 — 홈·수동제어 모두 자동제어 토글(`autoEnabled`)만
   * 보여주기로 했다(2026-08-04 결정). `power` 를 화면에 쓰게 되면 그때는 이 시각도
   * 함께 봐야 한다. 장치 상태는 `retain=true` 라 기기가 죽어도 마지막 값이 남아서,
   * 시각 없이는 **죽은 값과 최신값을 구분할 수 없다.**
   */
  updatedAt: string | null;
};

/**
 * 토글 저장 요청. **전체 교체다 — 세 값을 모두 보내야 한다.**
 *
 * 부분 전송을 허용하면 `false` 와 "안 보냄" 이 구분되지 않아 켜 둔 자동제어가
 * 조용히 꺼진다. 그래서 서버가 셋 다 `@NotNull` 로 받는다.
 */
export type DeviceControlUpdate = {
  coolingFan: boolean;
  airPump: boolean;
  waterPump: boolean;
};

type DevicesEnvelope = { devices: DeviceControl[] };

export async function getDeviceControls(
  userId: number,
  tankId: number,
): Promise<DeviceControl[] | null> {
  const result = await apiGet<DevicesEnvelope>(
    `/api/v1/tanks/${tankId}/devices`,
    { headers: { "X-User-Id": String(userId) }, timeoutMs: 6000 },
  );

  if (!result.ok) {
    console.warn("장치 상태를 받지 못했습니다:", result.reason);
    return null;
  }

  return result.data.devices;
}

/**
 * 토글 저장. 서버가 **다시 조회한 결과**를 돌려주므로 그걸 그대로 화면에 쓴다.
 *
 * ⚠️ 응답의 `power` 는 아직 안 바뀐다. 실제 전원은 기기가 `device/*` 로 알려 줄 때까지
 *    이전 값이다. 즉시 반영이 필요하면 `autoEnabled` 만 낙관적으로 바꾸고
 *    `power` 는 다음 조회를 기다려야 한다.
 */
export async function updateDeviceControls(
  userId: number,
  tankId: number,
  next: DeviceControlUpdate,
): Promise<DeviceControl[] | null> {
  const result = await apiPut<DevicesEnvelope>(
    `/api/v1/tanks/${tankId}/devices`,
    next,
    { headers: { "X-User-Id": String(userId) }, timeoutMs: 6000 },
  );

  if (!result.ok) {
    console.warn("장치 설정을 저장하지 못했습니다:", result.reason);
    return null;
  }

  return result.data.devices;
}

/** 서버 응답 배열 → PUT 본문. 장치 어휘가 그대로라 매핑이 이 함수 하나에만 있다. */
export function toUpdatePayload(devices: DeviceControl[]): DeviceControlUpdate {
  const on = (type: DeviceType) =>
    devices.find((d) => d.device === type)?.autoEnabled ?? false;

  return {
    coolingFan: on("COOLING_FAN"),
    airPump: on("AIR_PUMP"),
    waterPump: on("WATER_PUMP"),
  };
}
