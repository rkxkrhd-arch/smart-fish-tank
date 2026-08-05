import { apiGet, apiPost, apiPut } from "@/lib/api-client";

/**
 * 급여 — 즉시 급여 + 급여 설정.
 *
 * 두 경로가 한 파일에 있는 이유는 화면에서 **급여량 하나를 공유**하기 때문이다.
 * 파일을 나누면 "이 급여량이 어느 쪽 것인가" 를 화면 코드가 다시 설명해야 한다.
 *
 * ⚠️ **예약 목록(`/feeding-schedules`)은 없어졌다**(S15P11E205-249). 여러 건을 다루던 구조가
 *    설정 1건(`/feeding`)으로 바뀌었다 — 화면에 시각 입력이 하나뿐이라 목록일 이유가 없었고,
 *    목록이면 "못 받아온 것" 과 "0건" 을 헷갈릴 때 예약이 하나 더 생기는 사고가 났다.
 */

/**
 * 명령을 **보냈는가**. 사료가 실제로 나왔는가가 아니다.
 * 최종 판정은 급여기가 `commands/result` 로 보고해야 나온다.
 */
export type FeedDispatchStatus = "SENT" | "PENDING" | "FAILED";

export type FeedNowResult = {
  commandId: number;
  dispatchStatus: FeedDispatchStatus;
  /** 명령을 아예 만들지 못한 이유. 있으면 dispatchStatus 보다 이 문구가 우선이다. */
  rejectReason: string | null;
  /**
   * 기기가 급여할 양(그램). **저장된 설정값**이다 — 화면 입력칸의 초안이 아니다.
   *
   * 🔴 `durationSec` 은 없어졌다(S15P11E205-257). 모터 회전 시간은 기기가 자기 보정값으로
   *    계산하므로 서버가 알지 못한다.
   */
  amountG: number | null;
};

/**
 * 저장된 급여 설정.
 *
 * `feedTime`·`amountG` 는 **설정한 적 없으면 `null`** 이다. 서버가 기본값을 지어내지 않는다 —
 * 채워 주면 "사용자가 정한 값" 과 "우리가 지어낸 값" 이 구분되지 않는다.
 * 화면은 그때 자기 기본값(18:00 · 0.5g)을 보여주면 된다.
 */
export type FeedingSetting = {
  /** "HH:mm" 벽시계. 🔴 타임존을 붙이지 마라 — "매일 18:00" 은 반복 규칙이지 순간이 아니다. */
  feedTime: string | null;
  amountG: number | null;
  /**
   * 자동(예약) 급여를 실행할지. **수동 급여와 무관하다** — 꺼져 있어도 "지금 급여" 는 된다.
   *
   * 🔴 서버가 이 값을 `control/config` 의 `feeder` 키로 보낸다(S15P11E205-257).
   *    예약 실행만 막을 뿐 기기에 저장된 급여량은 지우지 않는다.
   */
  active: boolean;
  /**
   * 기기에 내려보낼 값이 갖춰졌는가 — 시각과 급여량이 **둘 다** 있는가.
   *
   * 🔴 `active` 와 무관하다(S15P11E205-257). `false` 면 기기에 급여량이 없다는 뜻이라
   *    **수동 급여도 불가능하다** — 명령에 급여량을 싣지 않기 때문이다.
   *    화면은 이 값이 `false` 면 "지금 급여" 를 막고 저장을 먼저 유도해야 한다.
   */
  publishable: boolean;
};

/** PUT 은 전체 교체다. 세 값이 모두 있어야 한다. */
export type FeedingSettingUpdate = {
  feedTime: string;
  amountG: number;
  active: boolean;
};

/**
 * 지금 급여한다.
 *
 * ⚠️ 발행에 실패해도 서버는 200 을 준다 — 4xx 를 주면 사용자가 재시도해 **사료가 두 번 나간다**.
 *    그래서 성공/실패 판단은 HTTP 상태가 아니라 rejectReason·dispatchStatus 로 한다.
 *
 * 🔴 **급여량을 보내지 않는다**(S15P11E205-257). 기기가 `config/feeder/schedules` 로 저장해 둔
 *    값으로 급여하기 때문에(급여기 MQTT 계약 3장) 요청에 실어도 반영되지 않는다.
 *    급여량을 바꾸려면 `updateFeedingSetting` 으로 **먼저 저장**해야 한다.
 *
 *    이전에는 `amountG` 를 받아 보냈다. 서버가 그 파라미터를 없앤 이유는 조용히 무시되는
 *    파라미터가 폴백보다 나쁘기 때문이다 — 화면이 보낸 값이 반영되지 않는데 반영된 것처럼 보인다.
 */
export async function feedNow(
  userId: number,
  tankId: number,
): Promise<FeedNowResult | null> {
  const result = await apiPost<FeedNowResult>(
    `/api/v1/tanks/${tankId}/feed`,
    undefined,
    { headers: { "X-User-Id": String(userId) }, timeoutMs: 8000 },
  );

  if (!result.ok) {
    console.warn("급여 명령을 보내지 못했습니다:", result.reason);
    return null;
  }

  return result.data;
}

export async function getFeedingSetting(
  userId: number,
  tankId: number,
): Promise<FeedingSetting | null> {
  const result = await apiGet<FeedingSetting>(
    `/api/v1/tanks/${tankId}/feeding`,
    { headers: { "X-User-Id": String(userId) }, timeoutMs: 6000 },
  );

  if (!result.ok) {
    console.warn("급여 설정을 받지 못했습니다:", result.reason);
    return null;
  }

  return result.data;
}

/**
 * 급여 설정 저장. **기기의 급여량을 바꾸는 유일한 경로다.**
 *
 * 저장이 커밋되면 서버가 토픽 둘을 발행한다(S15P11E205-257).
 *
 * - `config/feeder/schedules` — 시각·급여량. `retain=true`
 * - `control/config` — `{"feeder": active}`. 예약 실행만 켜고 끈다
 *
 * 🔴 이전에는 `active=false` 일 때 **빈 배열**을 보내 기기가 예약을 잊게 했다. 그러면
 *    기기에 저장된 급여량까지 지워져 **수동 급여도 불가능해진다** — 수동 급여 명령에는
 *    급여량이 실리지 않기 때문이다. 그래서 끄기는 `control/config` 로만 표현한다.
 */
export async function updateFeedingSetting(
  userId: number,
  tankId: number,
  next: FeedingSettingUpdate,
): Promise<FeedingSetting | null> {
  const result = await apiPut<FeedingSetting>(
    `/api/v1/tanks/${tankId}/feeding`,
    next,
    { headers: { "X-User-Id": String(userId) }, timeoutMs: 6000 },
  );

  if (!result.ok) {
    console.warn("급여 설정을 저장하지 못했습니다:", result.reason);
    return null;
  }

  return result.data;
}
