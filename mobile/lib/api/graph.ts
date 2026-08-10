import { apiGet } from "@/lib/api-client";

/** 서버 계약. 활동량(ACTIVITY)은 아직 화면에 붙이지 않았다. */
export type GraphMetric = "TEMPERATURE" | "PH" | "AMMONIA" | "ACTIVITY";

/** 묶음 단위. 서버가 지원하는 건 이 둘뿐이다. */
export type GraphInterval = "HOUR" | "DAY";

export type AmmoniaLevel = "SAFE" | "ALERT" | "ALARM" | "TOXIC";

/**
 * 그래프 점 하나. 한 시간 또는 하루를 묶은 값이다.
 *
 * 연속형(수온·pH)은 avg·min·max 를, 등급형(암모니아)은 level 을 쓴다.
 * 서버가 둘을 한 타입으로 내려주고 안 쓰는 쪽을 null 로 채운다.
 */
export type GraphPoint = {
  bucketStart: string;
  avg: number | null;
  min: number | null;
  max: number | null;
  level: AmmoniaLevel | null;
  count: number;
};

export type GraphHistory = {
  tankId: number;
  metric: GraphMetric;
  interval: GraphInterval;
  from: string;
  to: string;
  nextCursor: string | null;
  hasMore: boolean;
  pointCount: number;
  points: GraphPoint[];
};

/**
 * 아래 통계 바에 쓰는 값.
 *
 * ⚠️ interval 과 무관하게 **항상 지난 24시간**이다(서버 실측 확인).
 *    시간↔일 을 전환해도 이 값은 안 바뀌므로 metric 당 한 번만 받으면 된다.
 *
 * 연속형은 max·avg·min, 암모니아는 worstLevel·abnormalCount 를 쓴다.
 */
export type GraphSummary = {
  tankId: number;
  metric: GraphMetric;
  unit: string;
  from: string;
  to: string;
  sampleCount: number;
  max: number | null;
  avg: number | null;
  min: number | null;
  worstLevel: AmmoniaLevel | null;
  abnormalCount: number | null;
  lastReceivedAt: string | null;
};

/**
 * AI 요약 카드에 들어갈 한 문단.
 *
 * ⚠️ history·summary 와 달리 **interval 이 결과를 바꾼다.** 요약 문장이 화면에 그려진
 *    버킷을 보고 만들어지기 때문이다. 그래서 캐시 키가 metric + interval 이다.
 *
 * source 는 이 문장이 어디서 왔는지다. FE 는 쓰지 않고, 사람이 앱만 보고
 * "모델이 답했다" 와 "모델을 못 불렀다" 를 구별하려고 서버가 실어 보낸다.
 *   MODEL    모델이 실제로 답했다
 *   NO_DATA  표본이 0건이라 부르지 않았다 (정상)
 *   FALLBACK 호출·해석이 실패해 고정 문구가 왔다
 */
export type GraphAiSummary = {
  tankId: number;
  metric: GraphMetric;
  interval: GraphInterval;
  summary: string;
  source: "MODEL" | "NO_DATA" | "FALLBACK";
};

/**
 * 버킷 이력 한 페이지.
 *
 * 🔴 **`size` 를 반드시 보낸다.** 서버 기본값이 10이라(`GraphQueryService.DEFAULT_SIZE`)
 *    안 보내면 시간 탭이 10시간, 일 탭이 10일치만 온다 — 아래 통계 바는 "최근 24시간"
 *    이라고 말하는데 위 그래프는 10시간짜리인 상태가 된다. 상한 100은 서버가 자른다.
 *
 * @param cursor 이 페이지 창의 **배타 상한**. 없으면 지금부터 뒤로 `size` 칸이다.
 *   더 과거를 받으려면 직전 응답의 `nextCursor` 를 그대로 넣는다.
 *
 *   🔴 커서를 응답 데이터에서 직접 만들지 마라. 서버는 `from = cursor − size × interval` 로
 *      **시간 격자에서** 창을 잡는다. 그래서 한 페이지가 통째로 비어도 다음 커서가 나오고
 *      페이징이 안 막힌다(`GraphHistoryResponse` 주석). 가장 오래된 점에서 커서를 뽑으면
 *      빈 구간에서 영구히 멈춘다.
 */
export async function getGraphHistory(
  userId: number,
  tankId: number,
  metric: GraphMetric,
  interval: GraphInterval,
  size: number,
  cursor?: string,
): Promise<GraphHistory | null> {
  const query =
    `metric=${metric}&interval=${interval}&size=${size}` +
    (cursor ? `&cursor=${encodeURIComponent(cursor)}` : "");

  const result = await apiGet<GraphHistory>(
    `/api/v1/tanks/${tankId}/graph/history?${query}`,
    { headers: { "X-User-Id": String(userId) }, timeoutMs: 6000 },
  );

  if (!result.ok) {
    console.warn(`그래프(${metric}/${interval})를 받지 못했습니다:`, result.reason);
    return null;
  }

  return result.data;
}

export async function getGraphSummary(
  userId: number,
  tankId: number,
  metric: GraphMetric,
): Promise<GraphSummary | null> {
  const result = await apiGet<GraphSummary>(
    `/api/v1/tanks/${tankId}/graph/summary?metric=${metric}&interval=DAY`,
    { headers: { "X-User-Id": String(userId) }, timeoutMs: 6000 },
  );

  if (!result.ok) {
    console.warn(`그래프 통계(${metric})를 받지 못했습니다:`, result.reason);
    return null;
  }

  return result.data;
}

/**
 * AI 요약 한 문단.
 *
 * 🔴 **timeoutMs 가 다른 두 요청보다 길다.** 서버가 모델을 실제로 부르면 2~5초가 걸리고,
 *    6초로 두면 정상 응답을 우리 쪽에서 먼저 끊어버린다. 그래프 본체와 분리된 요청이라
 *    이 시간이 길어도 차트는 이미 그려져 있다.
 *
 * 서버는 모델을 못 불러도 200 + 고정 문구를 준다. 그래서 여기서 null 이 나오는 것은
 * **네트워크·서버 자체의 실패**뿐이다.
 */
export async function getGraphAiSummary(
  userId: number,
  tankId: number,
  metric: GraphMetric,
  interval: GraphInterval,
): Promise<GraphAiSummary | null> {
  const result = await apiGet<GraphAiSummary>(
    `/api/v1/tanks/${tankId}/graph/ai-summary?metric=${metric}&interval=${interval}`,
    { headers: { "X-User-Id": String(userId) }, timeoutMs: 15000 },
  );

  if (!result.ok) {
    console.warn(`AI 요약(${metric}/${interval})을 받지 못했습니다:`, result.reason);
    return null;
  }

  return result.data;
}
