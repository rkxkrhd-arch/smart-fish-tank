import { useCallback, useSyncExternalStore } from "react";

import {
  GraphHistory,
  GraphInterval,
  GraphMetric,
  GraphSummary,
  getGraphAiSummary,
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
 * ⚠️ summary 와 aiSummary 는 캐시 키가 **metric 하나**다. history 만 metric+interval 로 나눈다.
 *    summary 는 서버가 언제나 24시간으로 주기 때문이고, aiSummary 는 아래를 참고.
 *
 * 🔴 aiSummary 는 refreshGraph 에 넣지 않는다.
 *    refreshGraph 는 Promise.all 을 await 한 뒤 한 번에 setState 하므로, 여기에 AI 호출을
 *    끼우면 지표 3개가 다 끝날 때까지 **그래프가 아예 안 그려진다.**
 *    서버가 엔드포인트를 분리해도 FE 에서 다시 묶이면 의미가 없다.
 *    그래서 AI 요약만 지연 로딩이다 — 탭을 볼 때 그 지표 하나만 받는다.
 */

type HistoryKey = `${GraphMetric}:${GraphInterval}`;

/**
 * 한 번에 받아 오는 버킷 개수.
 *
 * 🔴 **안 보내면 서버가 10개만 준다**(`GraphQueryService.DEFAULT_SIZE`). 시간 탭이
 *    10시간짜리가 되어, 아래 값 바가 말하는 "최근 24시간" 과 위 그래프가 서로 다른
 *    기간을 보여준다. 그동안 이게 안 보였던 건 아무도 `size` 를 안 보냈기 때문이다.
 *
 * 시간은 24(하루), 일은 30(한 달)이다 — 화면이 처음부터 제 이름값을 하는 크기이면서,
 * 왼쪽으로 더 밀면 같은 크기로 한 페이지씩 과거가 붙는다. 서버 상한은 100이다.
 */
const PAGE_SIZE: Record<GraphInterval, number> = { HOUR: 24, DAY: 30 };

/**
 * AI 요약을 만들 때 서버에 보내는 구간. **고정값이다.**
 *
 * 🔴 서버는 interval 에 따라 다른 문장을 만든다(화면에 그려진 버킷을 보고 쓰기 때문).
 *    그래도 FE 는 **지표당 하나만** 받아 시간/일 양쪽에 같은 문장을 쓴다(2026-08-04 결정).
 *
 *    이유 — 토글을 누를 때마다 모델 호출이 새로 나가면 2~5초짜리 요청이 왕복하고,
 *    같은 지표를 보는데 문장이 계속 바뀌어 사용자가 값이 변한 줄로 읽는다.
 *
 *    HOUR 인 이유는 화면 기본 구간이 시간이라서다(graph.tsx 의 `useState<RangeId>("hour")`).
 *    사용자가 가장 먼저 보는 화면과 문장이 일치한다.
 *
 * ⚠️ 대신 일 단위로 보는 동안에는 문장이 시간 단위 버킷을 근거로 한 것이다.
 *    통계 바(24시간 고정)와 같은 성격의 어긋남이고, 그쪽이 이미 그렇게 동작한다.
 */
const AI_SUMMARY_INTERVAL: GraphInterval = "HOUR";

/** 네트워크·서버 자체가 죽었을 때. 서버는 모델 실패도 200 + 문구로 주므로 여기까지 오는 일은 드물다. */
const AI_UNREACHABLE =
  "AI 요약을 지금 불러올 수 없습니다. 잠시 후 새로고침해 주세요.";

type State = {
  history: Partial<Record<HistoryKey, GraphHistory>>;
  summary: Partial<Record<GraphMetric, GraphSummary>>;
  /** 지표별 AI 요약 문장. 앱이 켜져 있는 동안 지표당 한 번만 받는다. 구간은 공유한다. */
  aiSummary: Partial<Record<GraphMetric, string>>;
  /** 지금 요청이 나가 있는 지표. 같은 지표를 두 번 부르지 않으려고 둔다. */
  aiPending: Partial<Record<GraphMetric, true>>;
  /**
   * 받아보려 했는데 못 받은 지표.
   *
   * 🔴 이게 없으면 **아직 시작 안 한 것**과 **실패한 것**을 구별할 수 없다. 그러면 첫 렌더에서
   *    "불러올 수 없습니다" 가 잠깐 떴다가 "만들고 있어요" 로 바뀌는 깜빡임이 생긴다.
   */
  aiFailed: Partial<Record<GraphMetric, true>>;
  /**
   * 과거 페이지를 지금 받고 있는 조합.
   *
   * 🔴 없으면 **같은 페이지를 수십 번 요청한다.** 왼쪽 끝 판정이 스크롤 이벤트마다(16ms)
   *    돌아서, 응답이 도착하기 전까지 계속 참이기 때문이다.
   */
  olderPending: Partial<Record<HistoryKey, true>>;
  /** 마지막으로 서버에서 받아온 시각. 화면에 "마지막 갱신"으로 보여준다. */
  updatedAt: number | null;
  loading: boolean;
  failed: boolean;
};

let state: State = {
  history: {},
  summary: {},
  aiSummary: {},
  aiPending: {},
  aiFailed: {},
  olderPending: {},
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

  // 🔴 활동량을 넣었다 (S15P11E205-273). vision_result 가 아직 0행이라 빈 응답이 오지만,
  //    빼 두면 화면이 활동량 탭에서 영원히 캐시 미스가 되어 "표시할 데이터가 없어요" 와
  //    "아직 안 받아왔다" 를 구별할 수 없다. 응답이 작아 왕복 두 번이 늘어도 부담이 없다.
  const metrics: GraphMetric[] = ["TEMPERATURE", "PH", "AMMONIA", "ACTIVITY"];
  const intervals: GraphInterval[] = ["HOUR", "DAY"];

  const [histories, summaries] = await Promise.all([
    Promise.all(
      metrics.flatMap((metric) =>
        intervals.map(async (interval) => ({
          key: `${metric}:${interval}` as HistoryKey,
          data: await getGraphHistory(
            userId,
            tankId,
            metric,
            interval,
            PAGE_SIZE[interval],
          ),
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
    // 새로고침은 첫 페이지로 되돌리는 것이다. 받던 과거 페이지 표시가 남아 있으면
    // 그 응답이 도착했을 때 이미 없는 캐시에 이어붙는다.
    olderPending: {},
    updatedAt: gotAny ? Date.now() : state.updatedAt,
    loading: false,
    failed: !gotAny,
  });
}

/**
 * 이 조합의 **더 과거** 한 페이지를 받아 앞에 이어붙인다. 그래프를 왼쪽 끝까지 밀면 불린다.
 *
 * 🔴 `nextCursor` 가 `null` 이면 아무것도 안 한다 — 그게 서버가 말하는 "여기가 끝" 이다
 *    (`hasMore` 와 한 곳에서 같이 정해진다). 이걸 안 보고 커서를 계속 뒤로 밀면
 *    **데이터가 영영 없는 지표에서 빈 페이지가 끝없이 나온다.**
 *
 * 🔴 `to` 는 **첫 페이지 것을 그대로 둔다.** 이 값이 x축 라벨의 기준시각이라
 *    (`withAnchors` 의 `windowEnd`), 과거 페이지의 `to` 로 덮으면 "현재" 가 과거로
 *    옮겨가고 축 라벨이 통째로 밀린다.
 */
async function loadOlder(
  metric: GraphMetric,
  interval: GraphInterval,
): Promise<void> {
  const key = `${metric}:${interval}` as HistoryKey;
  const current = state.history[key];

  if (!current?.nextCursor || state.olderPending[key]) return;

  setState({ olderPending: { ...state.olderPending, [key]: true } });

  const [userId, tankId] = await Promise.all([getUserId(), getSensorTankId()]);

  const page =
    userId === null || tankId === null
      ? null
      : await getGraphHistory(
          userId,
          tankId,
          metric,
          interval,
          PAGE_SIZE[interval],
          current.nextCursor,
        );

  // 기다리는 동안 새로고침이 캐시를 갈아 끼웠을 수 있다. 그때 이어붙이면 이미 화면에
  // 없는 창에 과거를 붙이게 된다 — 커서가 그대로일 때만 반영한다.
  const latest = state.history[key];
  if (page && latest && latest.nextCursor === current.nextCursor) {
    setState({
      history: {
        ...state.history,
        [key]: {
          ...latest,
          from: page.from,
          nextCursor: page.nextCursor,
          hasMore: page.hasMore,
          points: [...page.points, ...latest.points],
          pointCount: page.points.length + latest.points.length,
        },
      },
    });
  }

  const nextPending = { ...state.olderPending };
  delete nextPending[key];
  setState({ olderPending: nextPending });
}

/**
 * 이 조합의 AI 요약을 아직 안 받았으면 받아둔다. 이미 있거나 요청 중이면 아무것도 안 한다.
 *
 * 서버에 캐시가 없어(2026-08-04 결정) 호출마다 모델을 부르므로 2~5초가 걸린다.
 * 그래서 같은 조합을 두 번 부르지 않는 것이 중요하다 — aiPending 이 그 역할이다.
 *
 * 🔴 실패하면 문구를 캐시하지 않는다. 캐시하면 앱을 다시 켜기 전까지 재시도할 방법이 없다.
 */
async function ensureAiSummary(metric: GraphMetric): Promise<void> {
  if (state.aiSummary[metric] || state.aiPending[metric]) return;

  markAiPending(metric, true);

  const [userId, tankId] = await Promise.all([getUserId(), getSensorTankId()]);
  if (userId === null || tankId === null) {
    // 저장된 어항 번호가 없다. 온보딩을 안 거쳤다는 뜻이라 다시 불러도 같다.
    markAiFailed(metric, true);
    markAiPending(metric, false);
    return;
  }

  const result = await getGraphAiSummary(
    userId,
    tankId,
    metric,
    AI_SUMMARY_INTERVAL,
  );

  // 성공했을 때만 캐시한다. 서버는 모델을 못 불러도 200 + 고정 문구를 주므로,
  // 여기서 null 인 것은 네트워크가 끊긴 경우다 — 그건 다시 시도할 값이 있다.
  if (result) {
    setState({ aiSummary: { ...state.aiSummary, [metric]: result.summary } });
  }
  markAiFailed(metric, result === null);
  markAiPending(metric, false);
}

/** 새로고침 버튼용. 캐시를 버리고 다시 받는다. */
async function refreshAiSummary(metric: GraphMetric): Promise<void> {
  const next = { ...state.aiSummary };
  delete next[metric];
  setState({ aiSummary: next });
  markAiFailed(metric, false);

  await ensureAiSummary(metric);
}

/**
 * pending 표시를 켜고 끈다.
 *
 * 매번 최신 state 에서 복사하는 이유 — 두 조합이 동시에 나가 있을 때 오래된 사본을 쓰면
 * 나중에 끝난 쪽이 먼저 끝난 쪽의 pending 을 되살린다.
 */
function markAiPending(metric: GraphMetric, pending: boolean) {
  const next = { ...state.aiPending };
  if (pending) {
    next[metric] = true;
  } else {
    delete next[metric];
  }
  setState({ aiPending: next });
}

function markAiFailed(metric: GraphMetric, failed: boolean) {
  const next = { ...state.aiFailed };
  if (failed) {
    next[metric] = true;
  } else {
    delete next[metric];
  }
  setState({ aiFailed: next });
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

  /** 이 조합에 더 과거가 남아 있는가. 없으면 왼쪽 끝에 닿아도 요청하지 않는다. */
  const hasOlderOf = useCallback(
    (metric: GraphMetric, interval: GraphInterval) =>
      snapshot.history[`${metric}:${interval}`]?.nextCursor != null,
    [snapshot.history],
  );

  /**
   * 이 조합의 AI 요약 문장.
   *
   * 🔴 아직 못 받았어도 **빈 문자열을 돌려주지 않는다.** 빈 카드는 실패가 성공처럼 보이는
   *    화면이다. 받는 중이면 그렇다고 말하고, 못 받았으면 다시 시도하라고 말한다.
   */
  /** 지표 하나에 문장 하나. 시간/일 토글은 이 값을 바꾸지 않는다. */
  const aiSummaryOf = useCallback(
    (metric: GraphMetric) => {
      if (snapshot.aiSummary[metric]) return snapshot.aiSummary[metric]!;
      if (snapshot.aiFailed[metric]) return AI_UNREACHABLE;
      // 요청 중이거나 아직 시작 전이다. 둘 다 곧 채워지므로 같은 문장을 쓴다.
      return "AI 요약을 만들고 있어요…";
    },
    [snapshot.aiSummary, snapshot.aiFailed],
  );

  return {
    historyOf,
    summaryOf,
    aiSummaryOf,
    updatedAt: snapshot.updatedAt,
    loading: snapshot.loading,
    failed: snapshot.failed,
    /** 한 번이라도 받아본 적이 있나. 첫 진입 자동 갱신 판단에 쓴다. */
    loaded: snapshot.updatedAt !== null,
    refresh: refreshGraph,
    hasOlderOf,
    loadOlder,
    ensureAiSummary,
    refreshAiSummary,
  };
}
