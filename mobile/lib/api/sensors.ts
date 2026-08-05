import { AlertStage } from "@/constants/alert-stage";
import { apiGet } from "@/lib/api-client";

/**
 * 센서 최신값 — `GET /api/v1/tanks/{tankId}/sensors/latest`.
 *
 * <h2>왜 MQTT 만으로는 안 되나</h2>
 *
 * 앱은 이미 telemetry 를 MQTT 로 직접 구독한다(`use-telemetry.ts`). 그런데 그 페이로드에
 * **염도가 없다** — 하드웨어에 염도 센서가 없어서(`topics.py` 의 `TELEMETRY_FIELDS` 에
 * `salinity` 가 없다) 서버가 수위 접점 두 개에서 증발 보존으로 역산하는 값이다.
 *
 * 🔴 **그 계산을 앱에서 다시 하지 마라.** 접점 높이·기준 염도·환산 앵커가 전부 서버에 있고,
 *    한 벌 더 만드는 순간 어느 쪽이 맞는지 알 수 없어진다. 이 저장소가 반복해서 데인 유형이다.
 *    앱은 MQTT 를 **"새 값이 나왔다" 는 신호**로만 쓰고 값은 이 API 에서 받는다.
 */

/**
 * 센서 한 칸.
 *
 * `value` 는 센서마다 의미가 다르다 — 수온·pH·염도는 실제 값이지만
 * 수위는 등급 코드(0·1·2), 암모니아는 서수다. 그래서 등급은 `value` 가 아니라
 * `stage` 가 들고 있다.
 */
export type SensorLatestItem = {
  /** TEMPERATURE · PH · AMMONIA · WATER_LEVEL · FRESHWATER_LEVEL · SALINITY */
  sensorType: string;
  /**
   * 센서값. **염도는 ppt 다** — 화면에는 `sg` 를 써라.
   *
   * 🔴 판정 구간(`marine_species` 26.60~33.20)과 그래프가 ppt 라 저장·계산은 그 단위로
   *    통일돼 있다. 사용자가 비중계로 읽고 입력하는 값은 SG 라서 화면 단위는 다르다.
   */
  value: number | null;
  unit: string | null;
  status: string | null;
  measuredAt: string;
  receivedAt: string;
  /** 우리가 **받은 지** 몇 초 지났나. 기기 시계가 +9시간이라 `measuredAt` 은 못 쓴다. */
  ageSeconds: number;
  /**
   * 값이 낡았나.
   *
   * 🔴 telemetry 가 `retain=true` 라 Pico 가 꺼져 있어도 앱 재시작 때 옛 값이
   *    "현재값" 으로 재배달된다. 이 칸이 그걸 막는 유일한 방어선이다.
   */
  stale: boolean;
  clockSkewSeconds: number;
  /**
   * 정상/주의/위험 배지. **서버가 정본이다.**
   *
   * 🔴 `null` 을 `NORMAL` 로 읽지 마라. "모른다" 와 "정상" 은 다르다 —
   *    어종이 0행이면 수온·pH 가, 암모니아·보충통은 항상 `null` 이다.
   */
  stage: AlertStage | null;
  /**
   * 염도 전용 — 이 추정치를 만든 수위 등급.
   *
   * 염도는 접점 두 개에서 역산한 값이라 **관측 가능한 값이 셋뿐**인데 `value` 는
   * `35.3853` 처럼 넷째 자리까지 나와 측정값처럼 보인다. 이 칸이 그 거짓 정밀도의 해답이다.
   */
  levelState: "NORMAL" | "CAUTION" | "DANGER" | null;
  /**
   * 염도 전용 — 같은 값을 **비중(SG)** 으로 환산한 것. 다른 센서는 `null`.
   *
   * 🔴 **화면에는 이걸 쓴다.** 사용자가 비중계로 읽고 온보딩·수동 제어에 입력하는 값이
   *    SG 라서, ppt 로 보여주면 자기가 넣은 1.023 과 화면의 30.56 이 따로 논다.
   *
   * 🔴 **앱에서 ppt→SG 환산을 구현하지 마라.** 환산 앵커(1.020=26.60 · 1.025=33.20)가
   *    서버에 한 벌 있고(`SalinityUnits`), 한 벌 더 만들면 앵커가 바뀌는 날 한쪽이 남는다.
   *
   * ⚠️ ppt 를 되돌린 값이라 사용자가 입력한 SG 와 **마지막 자리가 다를 수 있다.**
   *
   * 🔴 **`?` 가 붙어 있다 — 없을 수 있는 필드다.** S15P11E205-271 에서 추가돼서 그 이전
   *    서버는 이 키를 아예 안 보낸다. `=== null` 로만 검사하면 `undefined` 가 통과해
   *    `.toFixed()` 에서 화면이 죽는다. 쓸 때 반드시 `?? null` 로 받아라.
   */
  sg?: number | null;
};

export type SensorLatest = {
  tankId: number;
  serverTime: string;
  sensors: SensorLatestItem[];
};

/**
 * 센서별 최신 1건.
 *
 * ⚠️ "최신 `measuredAt` 의 행 전부" 가 아니라 **센서마다 각각** 최신 1건이다.
 *    pH·암모니아 센서가 고장나 행 자체가 없는 기간이 있어서, 한 시각으로 묶으면
 *    그 두 센서가 통째로 빠진다.
 *
 * 🔴 `tankId` 는 센서 어항(`getSensorTankId()`)이다. 개인 어항을 넘기면 센서 행이 0건이다.
 */
export async function getLatestSensors(
  userId: number,
  tankId: number,
): Promise<SensorLatest | null> {
  const result = await apiGet<SensorLatest>(
    `/api/v1/tanks/${tankId}/sensors/latest`,
    { headers: { "X-User-Id": String(userId) }, timeoutMs: 6000 },
  );

  if (!result.ok) {
    console.warn("센서 최신값을 받지 못했습니다:", result.reason);
    return null;
  }

  return result.data;
}

/** 센서 한 칸을 뽑는다. 없으면 `null` — 그 센서의 행이 아직 없다는 뜻이다. */
export function pickSensor(
  latest: SensorLatest | null,
  sensorType: string,
): SensorLatestItem | null {
  return latest?.sensors.find((s) => s.sensorType === sensorType) ?? null;
}
