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
  amountG: number | null;
  durationSec: number | null;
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
  active: boolean;
  /**
   * 기기에 내려갈 수 있는 상태인가. `active` 가 켜져 있어도 시각이나 양이 없으면 `false` 다.
   * 화면이 "설정 미완성" 을 표시할 근거다.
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
 * @param amountG 급여량(그램). 생략하면 저장된 설정 → 서버 기본값 순으로 대체된다
 */
export async function feedNow(
  userId: number,
  tankId: number,
  amountG?: number,
): Promise<FeedNowResult | null> {
  const result = await apiPost<FeedNowResult>(
    `/api/v1/tanks/${tankId}/feed`,
    amountG === undefined ? undefined : { amountG },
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
 * 급여 설정 저장.
 *
 * 커밋 후 서버가 `config/feeder/schedules` 를 `retain=true` 로 재발행한다.
 * `active=false` 면 **빈 배열**이 나가 기기가 예약을 잊는다 — 그게 자동 급여 OFF 다.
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
