import { useCallback, useSyncExternalStore } from "react";

import {
  GraphHistory,
  GraphInterval,
  GraphMetric,
  GraphSummary,
  getGraphHistory,
  getGraphSummary,
} from "@/lib/api/graph";
import { getSensorTankId, getUserId } from "@/lib/storage";

/**
 * 그래프 데이터 캐시.
 *
 * 탭(지표 4개)과 구간(2개)을 오갈 때마다 서버에 묻지 않으려고 받아둔 걸 들고 있는다.
 * 데이터가 시간 단위로 묶여 있어 같은 시간 안에 여러 번 받아도 값이 거의 안 바뀐다.
 *
 * 화면 컴포넌트가 아니라 모듈 레벨에 두는 이유 — 화면 안 useState 에 두면
 * 다른 탭으로 갔다 오는 순간 캐시가 날아간다.
 *
 * ⚠️ summary 는 interval 과 무관하게 항상 지난 24시간이다.
 *    그래서 캐시 키가 metric 하나뿐이다. history 만 metric+interval 로 나눈다.
 */

type HistoryKey = `${GraphMetric}:${GraphInterval}`;

type State = {
  history: Partial<Record<HistoryKey, GraphHistory>>;
  summary: Partial<Record<GraphMetric, GraphSummary>>;
  /** 마지막으로 서버에서 받아온 시각. 화면에 "마지막 갱신"으로 보여준다. */
  updatedAt: number | null;
  loading: boolean;
  failed: boolean;
};

let state: State = {
  history: {},
  summary: {},
  updatedAt: null,
  loading: false,
  failed: false,
};

const listeners = new Set<() => void>();

function setState(next: Partial<State>) {
  state = { ...state, ...next };
  listeners.forEach((l) => l());
}

function subscribe(listener: () => void) {
  listeners.add(listener);
  return () => listeners.delete(listener);
}

function getSnapshot() {
  return state;
}

/**
 * 서버에서 다시 받아 캐시를 통째로 교체한다.
 *
 * 지표별로 나눠 받지 않고 한 번에 다 받는다 — 요청은 늘지만 왕복이 한 묶음으로 끝나서,
 * 탭을 옮길 때마다 로딩이 걸리는 것보다 낫다. 응답이 작아서 부담도 없다.
 */
async function refreshGraph(): Promise<void> {
  if (state.loading) return;

  setState({ loading: true });

  const [userId, tankId] = await Promise.all([getUserId(), getSensorTankId()]);

  if (userId === null || tankId === null) {
    setState({ loading: false, failed: true });
    return;
  }

  // 활동량은 아직 화면에 안 붙였다. 받아둘 이유가 없어 뺀다.
  const metrics: GraphMetric[] = ["TEMPERATURE", "PH", "AMMONIA"];
  const intervals: GraphInterval[] = ["HOUR", "DAY"];

  const [histories, summaries] = await Promise.all([
    Promise.all(
      metrics.flatMap((metric) =>
        intervals.map(async (interval) => ({
          key: `${metric}:${interval}` as HistoryKey,
          data: await getGraphHistory(userId, tankId, metric, interval),
        })),
      ),
    ),
    Promise.all(
      metrics.map(async (metric) => ({
        metric,
        data: await getGraphSummary(userId, tankId, metric),
      })),
    ),
  ]);

  const nextHistory: State["history"] = {};
  for (const { key, data } of histories) {
    if (data) nextHistory[key] = data;
  }

  const nextSummary: State["summary"] = {};
  for (const { metric, data } of summaries) {
    if (data) nextSummary[metric] = data;
  }

  // 하나도 못 받았으면 실패로 본다. 일부만 받았으면 받은 것만 보여준다 —
  // pH 가 아직 안 들어오는 상황에서 수온까지 못 보게 할 이유가 없다.
  const gotAny =
    Object.keys(nextHistory).length > 0 || Object.keys(nextSummary).length > 0;

  setState({
    history: nextHistory,
    summary: nextSummary,
    updatedAt: gotAny ? Date.now() : state.updatedAt,
    loading: false,
    failed: !gotAny,
  });
}

export function useGraphStore() {
  const snapshot = useSyncExternalStore(subscribe, getSnapshot);

  const historyOf = useCallback(
    (metric: GraphMetric, interval: GraphInterval) =>
      snapshot.history[`${metric}:${interval}`],
    [snapshot.history],
  );

  const summaryOf = useCallback(
    (metric: GraphMetric) => snapshot.summary[metric],
    [snapshot.summary],
  );

  return {
    historyOf,
    summaryOf,
    updatedAt: snapshot.updatedAt,
    loading: snapshot.loading,
    failed: snapshot.failed,
    /** 한 번이라도 받아본 적이 있나. 첫 진입 자동 갱신 판단에 쓴다. */
    loaded: snapshot.updatedAt !== null,
    refresh: refreshGraph,
  };
}
