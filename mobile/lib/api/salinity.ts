import { apiGet, apiPut } from "@/lib/api-client";

/**
 * 기준 염도 — `GET·PUT /api/v1/tanks/{tankId}/salinity` (S15P11E205-252).
 *
 * <h2>🔴 `tankId` 는 센서 어항이다</h2>
 *
 * `getSensorTankId()` 가 주는 값을 넘긴다. 개인 어항(`myTankId`)을 넘기면
 * **200 으로 저장되고 염도 추정에는 반영되지 않는다** — 서버가 센서 어항의 기준값만
 * 읽어 수위에서 염도를 역산하기 때문이다. 자동제어·급여와 같은 규율이다.
 *
 * <h2>왜 `/settings` 가 아니라 따로인가</h2>
 *
 * `PUT /tanks/{id}/settings` 는 자동제어 세 축의 전체 교체이고 그 요청이 그대로
 * `control/config` MQTT 페이로드가 된다. 펌웨어는 정확히 네 키만 받고 모르는 키가 있으면
 * **메시지 전체를 거부**하므로 염도를 거기 실을 수 없다. 급여(`/feeding`)와 같은 이유다.
 */

/**
 * 저장된 기준 염도.
 *
 * 🔴 **세 값이 모두 `null` 일 수 있다** — 아직 정한 적 없는 어항이다. 서버가 404 가 아니라
 *    200 으로 준다(어항은 있고 권한도 있다, 없는 것은 "값" 이다). 화면은 그때
 *    오류가 아니라 입력 폼을 띄워야 한다.
 */
export type SalinityBaseline = {
  /**
   * 비중. 화면에 보여주고 사용자가 입력하는 단위다.
   *
   * ⚠️ 서버가 `ppt` 를 되돌린 값이라 **보낸 값과 마지막 자리가 다를 수 있다**
   *    (저장이 `DECIMAL(10,4)` 이고 SG 는 5자리까지 준다). 화면에 남는 값은
   *    보낸 값이 아니라 이 값이어야 한다.
   */
  sg: number | null;
  /**
   * 저장 단위 그대로. 판정 구간(`marine_species.salinity_min/max` — 26.60~33.20)과
   * 같은 단위라 나란히 보여줄 수 있다.
   *
   * 🔴 **화면에서 SG↔ppt 환산을 다시 구현하지 마라.** 환산 앵커는 서버(`SalinityUnits`)에
   *    한 벌만 있어야 한다 — 두 벌이 되면 앵커를 고칠 때 한쪽이 남는다.
   */
  ppt: number | null;
  /**
   * 기준이 정해진 시각(UTC).
   *
   * 이 시각 **이전의 염도 기록은 옛 기준으로 계산된 값**이다. 서버가 과거 기록을
   * 다시 계산하지 않는다 — 그 값들은 그 시점의 기준으로 관측된 사실이라서다.
   */
  baselineAt: string | null;
};

export async function getSalinityBaseline(
  userId: number,
  tankId: number,
): Promise<SalinityBaseline | null> {
  const result = await apiGet<SalinityBaseline>(
    `/api/v1/tanks/${tankId}/salinity`,
    { headers: { "X-User-Id": String(userId) }, timeoutMs: 6000 },
  );

  if (!result.ok) {
    console.warn("기준 염도를 받지 못했습니다:", result.reason);
    return null;
  }

  return result.data;
}

/**
 * 기준 염도를 바꾼다. **비중(SG)으로 보낸다** — 사용자가 비중계로 읽는 값이 그것이다.
 * 서버가 ppt 로 환산해 저장한다.
 *
 * <h2>MQTT 로 나가지 않는다 — 급여·자동제어와 다른 점이다</h2>
 *
 * 하드웨어에 염도 센서가 없다. 이 값은 백엔드가 **수위에서 염도를 역산할 때만** 쓴다.
 * 대신 다음 telemetry(5초 주기)부터 새 기준으로 계산되므로, 저장하면 곧 홈 화면의
 * 염도 값이 따라 바뀐다.
 *
 * ⚠️ 범위를 벗어나면(1.0~1.1 밖) 서버가 400 을 준다. 온보딩 입력과 같은 범위이고
 *    화면도 같은 규칙을 쓴다(`parseSalinitySg`).
 */
export async function updateSalinityBaseline(
  userId: number,
  tankId: number,
  sg: number,
): Promise<SalinityBaseline | null> {
  const result = await apiPut<SalinityBaseline>(
    `/api/v1/tanks/${tankId}/salinity`,
    { sg },
    { headers: { "X-User-Id": String(userId) }, timeoutMs: 6000 },
  );

  if (!result.ok) {
    console.warn("기준 염도를 저장하지 못했습니다:", result.reason);
    return null;
  }

  return result.data;
}
