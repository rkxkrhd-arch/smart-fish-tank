import { ChartPoint, Nh3Level, Nh3Point } from "@/constants/graph-metrics";
import {
  AmmoniaLevel,
  GraphHistory,
  GraphInterval,
} from "@/lib/api/graph";

/**
 * 서버 응답을 차트 컴포넌트가 받는 형태로 옮긴다.
 *
 * 차트 쪽(TrendLineChart · AmmoniaChart)은 목업 시절 타입을 그대로 쓴다.
 * 여기서만 변환하면 차트 컴포넌트를 건드릴 일이 없다.
 */

/** x축 라벨을 몇 칸마다 표시할지. 전부 찍으면 글자가 겹친다. */
const ANCHOR_STEP = 6;

/**
 * 상대 라벨에 붙일 단위. 한 칸이 곧 한 버킷이라 버킷 단위와 같다.
 *
 * 🔴 단위 없이 "-3" 만 적으면 시간 탭인지 일 탭인지 라벨만 봐서는 알 수 없다.
 *    두 탭의 축이 똑같이 생겨서, 탭을 옮긴 것을 놓치면 3시간 전을 3일 전으로 읽는다.
 */
const OFFSET_UNIT: Record<GraphInterval, string> = { HOUR: "h", DAY: "d" };

/** 버킷 한 칸의 길이(ms). 한국은 서머타임이 없어 하루가 언제나 24시간이다. */
const STEP_MS: Record<GraphInterval, number> = {
  HOUR: 60 * 60 * 1000,
  DAY: 24 * 60 * 60 * 1000,
};

const LEVEL_LABEL: Record<AmmoniaLevel, Nh3Level> = {
  SAFE: "정상",
  ALERT: "주의",
  ALARM: "경고",
  TOXIC: "위험",
};

/**
 * 서버 시각을 **UTC 로** 읽는다.
 *
 * <h4>🔴 이걸 거치지 않으면 축이 9시간 밀린다</h4>
 *
 * 서버는 시각을 UTC 축으로 주면서 **오프셋을 붙이지 않는다** — `"2026-08-06T15:00:00"`.
 * 그런데 `new Date()` 는 오프셋 없는 문자열을 **로컬 시각**으로 읽는다(ES 사양).
 * 기기가 KST 라 UTC 15:00 이 KST 15:00 이 되어 9시간 어긋난다.
 *
 * 일 버킷은 서버가 KST 자정으로 자른 뒤 UTC 축으로 되돌려 놓기 때문에 언제나 `15:00Z` 다
 * (백엔드 `GraphInterval.truncate`). 그래서 로컬로 읽으면 **하루가 통째로 당겨져**
 * 오늘 데이터가 어제 날짜로 찍혔다.
 *
 * 여기서 UTC 로 파싱해 두면 뒤에서 `getHours()`·`getDate()` 같은 **로컬** 게터로 읽는 것이
 * 곧 KST 표기가 된다 — 변환이 한 번으로 끝난다.
 */
function asUtc(iso: string): string {
  return /(?:Z|[+-]\d{2}:?\d{2})$/.test(iso) ? iso : `${iso}Z`;
}

function axisLabel(iso: string, interval: GraphInterval): string {
  const d = new Date(asUtc(iso));
  if (Number.isNaN(d.getTime())) return "";

  if (interval === "HOUR") {
    return `${String(d.getHours()).padStart(2, "0")}:00`;
  }
  return `${d.getMonth() + 1}/${d.getDate()}`;
}

/**
 * 지금 버킷은 "현재", 그 앞은 ANCHOR_STEP 칸마다 시각을 표시한다.
 * 나머지는 상대 위치(시간 탭 `-3h` · 일 탭 `-3d`)로 두어 축이 빽빽해지지 않게 한다.
 *
 * <h4>🔴 오프셋은 배열 위치가 아니라 **실제 시각**으로 잰다</h4>
 *
 * 서버는 **빈 버킷을 행으로 만들지 않는다** — 격자를 채우면 구멍이 0 이 되어
 * "수온이 0도로 떨어졌다" 가 되기 때문이다(백엔드 `SensorGraphRepository`).
 * 그래서 점 배열에는 구멍이 있고, `n - 1 - i` 로 세면 **구멍 왼쪽 라벨이 전부 당겨진다** —
 * 실제로 4일 전인 점이 `-2d` 로 찍혔다.
 *
 * <h4>🔴 기준은 마지막 점이 아니라 창의 끝이다</h4>
 *
 * 마지막 점을 0 으로 잡으면 **수집이 멈춰도 그 점이 "현재" 라고 말한다.** `to` 는 서버가
 * 준 창의 열린 끝이라 한 칸 빼면 지금 버킷이고, 기기 시계가 틀려도 흔들리지 않는다.
 * 데이터가 밀려 있으면 마지막 점은 `-2d` 로 정직하게 나온다.
 *
 * @param windowEnd `history.to` — 창의 **열린** 끝(그 시각은 창에 포함되지 않는다)
 */
function withAnchors<T extends { bucketStart: string }>(
  points: T[],
  interval: GraphInterval,
  windowEnd: string,
): { label: string; isAnchor: boolean }[] {
  const stepMs = STEP_MS[interval];
  const endMs = Date.parse(asUtc(windowEnd));

  // `to` 를 못 읽으면 마지막 점을 기준으로 되돌아간다. 축이 한 칸 낙관적이 되지만
  // 라벨이 통째로 `-NaNd` 가 되는 것보다는 낫다.
  const lastMs = points.length
    ? Date.parse(asUtc(points[points.length - 1].bucketStart))
    : NaN;
  const nowBucketMs = Number.isFinite(endMs) ? endMs - stepMs : lastMs;

  return points.map((p, i) => {
    const offset = Math.round(
      (nowBucketMs - Date.parse(asUtc(p.bucketStart))) / stepMs,
    );

    // 지금 버킷. 창 끝을 넘는 값(음수)도 여기로 온다 — 미래를 "-(-1)d" 로 적지 않는다.
    if (!Number.isFinite(offset) || offset <= 0) {
      return { label: offset === 0 ? "현재" : axisLabel(p.bucketStart, interval),
               isAnchor: true };
    }

    const isAnchor = i === 0 || offset % ANCHOR_STEP === 0;
    return {
      label: isAnchor
        ? axisLabel(p.bucketStart, interval)
        : `-${offset}${OFFSET_UNIT[interval]}`,
      isAnchor,
    };
  });
}

/**
 * 툴팁 머리에 쓸 시각. 축 라벨과 달리 **항상 절대 표기**다.
 *
 * 축은 자리가 없어 "-3" 같은 상대 라벨을 섞지만, 툴팁은 사용자가 그 점을 직접 짚은 것이라
 * "언제" 가 가장 먼저 필요하다. 시간 단위에서는 날짜까지 적는다 — 24칸이면 자정을 넘어가고,
 * 그때 "03:00" 만 보이면 어제인지 오늘인지 알 수 없다.
 */
function tooltipLabel(iso: string, interval: GraphInterval): string {
  const d = new Date(asUtc(iso));
  if (Number.isNaN(d.getTime())) return "";

  const md = `${d.getMonth() + 1}/${d.getDate()}`;
  if (interval === "HOUR") {
    return `${md} ${String(d.getHours()).padStart(2, "0")}:00`;
  }
  return md;
}

/**
 * 수온·pH·활동량처럼 연속값인 지표. 버킷 평균을 점으로 쓴다.
 *
 * 🔴 `min`·`max`·`count` 를 **버리지 않는다** (S15P11E205-273). 서버가 버킷마다 이미
 * 내려주는 값이고, 이것이 터치 툴팁의 "그 시간 최저·최고" 가 된다. 이전에는 `avg` 만
 * 옮겨 담아서 같은 정보를 화면에서 볼 방법이 없었다.
 */
export function toChartPoints(
  history: GraphHistory | undefined,
  interval: GraphInterval,
): ChartPoint[] {
  if (!history) return [];

  // avg 가 없는 버킷은 그릴 값이 없다. 0으로 채우면 "수온 0도" 가 되어 거짓말이 된다.
  const points = history.points.filter((p) => p.avg !== null);
  const labels = withAnchors(points, interval, history.to);

  return points.map((p, i) => ({
    label: labels[i].label,
    isAnchor: labels[i].isAnchor,
    value: Number(p.avg),
    // null 을 0 으로 바꾸지 않는다 — 툴팁이 "최저 0" 을 띄우면 그래프와 다른 말을 한다.
    min: p.min === null ? undefined : p.min,
    max: p.max === null ? undefined : p.max,
    count: p.count,
    at: tooltipLabel(p.bucketStart, interval),
  }));
}

/** 암모니아는 등급형이다. 버킷마다 가장 나빴던 등급이 온다. */
export function toAmmoniaPoints(
  history: GraphHistory | undefined,
  interval: GraphInterval,
): Nh3Point[] {
  if (!history) return [];

  const points = history.points.filter((p) => p.level !== null);
  const labels = withAnchors(points, interval, history.to);

  return points.map((p, i) => ({
    label: labels[i].label,
    isAnchor: labels[i].isAnchor,
    level: LEVEL_LABEL[p.level as AmmoniaLevel],
    // 수온·pH 와 같은 함수를 쓴다 — 같은 자리에 뜨는 값이라 형식이 달라지면 안 된다.
    at: tooltipLabel(p.bucketStart, interval),
  }));
}

/** 소수 자리수를 지표마다 맞춘다. 수온 24.4923 을 그대로 띄우면 읽기 어렵다. */
export function formatStat(value: number | null, digits: number): string {
  return value === null ? "—" : value.toFixed(digits);
}

export function ammoniaLevelLabel(level: AmmoniaLevel | null): Nh3Level | "—" {
  return level === null ? "—" : LEVEL_LABEL[level];
}
