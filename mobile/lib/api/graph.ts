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

export async function getGraphHistory(
  userId: number,
  tankId: number,
  metric: GraphMetric,
  interval: GraphInterval,
): Promise<GraphHistory | null> {
  const result = await apiGet<GraphHistory>(
    `/api/v1/tanks/${tankId}/graph/history?metric=${metric}&interval=${interval}`,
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
