export const SCREEN_PADDING = 32;

/** 차트 카드의 좌우 여백 합. `graph.tsx` 의 `chartCard.paddingHorizontal × 2` 와 같아야 한다. */
export const CARD_PADDING = 12;
export const Y_AXIS_WIDTH = 40;

export const POINT_SPACING = 46;
export const BAR_WIDTH = 18;

/**
 * 그래프 면 **위**에 비워 두는 자리. 최댓값 근처 점·막대에 붙는 값 라벨(`26.51°C`)이
 * 여기에 그려진다.
 *
 * 🔴 **세 차트가 같은 값을 써야 한다.** 활동량만 26, 나머지가 20 이라 막대 그래프의
 *    x축 라벨 아랫부분이 6dp 잘려 나갔다 — 그 라벨이 곧 값을 고르는 자리다.
 *    막대 위 값 라벨이 18dp 라 그보다는 커야 한다.
 */
export const CHART_OVERFLOW_TOP = 26;

/** x축 라벨 한 줄(`XAxisLabelButton`)의 높이. */
export const X_AXIS_LABEL_HEIGHT = 16;

/**
 * gifted-charts 가 x축 라벨 자리로 plot 아래에 추가로 잡는 높이(에뮬레이터 실측 4dp).
 *
 * 직접 그리는 암모니아 차트에서 이걸 빼주지 않으면 축이 그만큼 아래로 내려가
 * 수온·pH 탭과 그래프 틀이 어긋난다.
 */
export const GIFTED_X_AXIS_EXTRA = 4;

/**
 * 그래프 면 위아래로 빠지는 높이. 위 여백 + x축 라벨 + gifted 가 더 잡는 몫.
 *
 * 🔴 **위 여백이 이미 여기 들어 있다.** 카드 쪽에서 `CHART_OVERFLOW_TOP` 을 한 번 더
 *    빼면 안 된다 — 그러면 같은 여백이 두 번 빠져서 차트가 카드보다 그만큼 짧아지고,
 *    **그래프 아래에 빈 띠가 남아 24시간 값 바와 사이가 벌어진다.** 뺄셈은 여기 한 번뿐이다.
 */
export const X_AXIS_HEIGHT =
  CHART_OVERFLOW_TOP + X_AXIS_LABEL_HEIGHT + GIFTED_X_AXIS_EXTRA;

/**
 * y축을 몇 칸으로 나누는가. **세 차트가 같은 값을 써야** 탭을 옮겨도 눈금이 같은 자리에 온다.
 * 암모니아는 등급이 4개라 이 값과 우연히 같은 게 아니라 같아야 맞다.
 */
export const CHART_SECTIONS = 4;

const MIN_PLOT_HEIGHT = 60;

/**
 * 카드가 준 높이를 그래프 면과 축 자리로 나눈다.
 *
 * 🔴 세 차트가 **모두** 이걸 거쳐야 한다. 한 차트라도 자기 식대로 높이를 잡으면 그만큼
 *    카드를 넘겨 잘리거나(overflow: hidden) 아래에 빈 띠가 남는다.
 *
 * ⚠️ 여기서 칸 높이를 정수로 맞추려 하지 마라 — <b>효과가 없다</b>(2026-08-07 실측).
 *
 * <p>최상단 눈금선이 y축과 만나는 곳에 1px 틈이 있어서 {@code plotHeight} 를
 * {@link CHART_SECTIONS} 의 배수로 내려 맞춰 봤다. 그런데 실측값이 이미 212(=4×53)라
 * 아무것도 바뀌지 않았고, 눈금 간격은 46.25dp 였다 — gifted-charts 가 {@code height} 가 아니라
 * <b>{@code overflowTop} 등을 뺀 185dp</b> 를 4로 나누기 때문이다. 그 뺄셈은 라이브러리 안에 있다.
 */
export function chartHeights(totalHeight: number) {
  const plotHeight = Math.max(totalHeight - X_AXIS_HEIGHT, MIN_PLOT_HEIGHT);
  return { plotHeight };
}

/**
 * 그래프가 실제로 그려지는 가로 폭.
 *
 * 세 차트가 같은 식을 각자 적어 두고 있었다. 한 곳이라도 어긋나면 탭을 옮길 때
 * 축이 옆으로 밀린다.
 */
export function chartViewportWidth(windowWidth: number): number {
  return windowWidth - SCREEN_PADDING - CARD_PADDING - Y_AXIS_WIDTH;
}

/* ── y축 ─────────────────────────────────────────────────────────────────── */

/** 눈금 간격으로 쓸 만한 값들. 3.7 같은 간격은 축을 읽기 어렵게 만든다. */
const NICE_STEPS = [1, 2, 2.5, 5, 10];

export type YScale = {
  /** 축 맨 아래 값 */
  base: number;
  /** 눈금 한 칸의 크기 */
  step: number;
  /** 축 전체 높이(= step × CHART_SECTIONS). gifted-charts 의 `maxValue` 는 base 를 뺀 값이다 */
  range: number;
  /**
   * 눈금 글자의 소수 자리수. **간격에서 나온다.**
   *
   * 🔴 지표의 표기 자리수(`METRICS.digits`)를 쓰면 안 된다. 수온은 2자리라 간격이
   *    0.5 인데도 "24.00°C" 를 찍게 되고, 그 글자는 40dp 축 칸에 안 들어가 잘린다.
   */
  digits: number;
};

/** 이 간격을 오차 없이 적는 데 필요한 소수 자리수. 0.5→1, 25→0, 0.25→2 */
function decimalsFor(step: number): number {
  for (let d = 0; d <= 6; d++) {
    if (Math.abs(step - Number(step.toFixed(d))) < 1e-9) return d;
  }
  return 6;
}

/** raw 언저리의 눈금 후보들을 작은 것부터. 찾는 쪽은 조건에 맞는 첫 값을 쓴다. */
function stepCandidates(raw: number, integerOnly: boolean): number[] {
  const safe = raw > 0 ? raw : 1;
  const exp = Math.floor(Math.log10(safe));

  const all = [exp - 1, exp, exp + 1, exp + 2].flatMap((e) =>
    NICE_STEPS.map((s) => s * Math.pow(10, e)),
  );

  return integerOnly ? all.filter((s) => Number.isInteger(s)) : all;
}

function pickStep(candidates: number[], fits: (step: number) => boolean): number {
  return candidates.find(fits) ?? candidates[candidates.length - 1];
}

/**
 * 수온·pH 처럼 **0에서 먼 연속값**의 y축.
 *
 * 0부터 그리면 수온 24~26 · pH 8.2 같은 값이 위쪽에 눌러붙어 변화가 안 보인다.
 * 실제 최소·최대 주변만 보여준다.
 *
 * 간격은 "최소·최대가 CHART_SECTIONS 칸 안에 들어가는 가장 작은 값"으로 고른다.
 * 간격부터 정하고 칸을 채우면 남는 위쪽 여백이 커진다(수온 24~27 인데 축이 32까지).
 *
 * @param minStep 눈금 간격의 하한. 이 지표를 **글로 쓸 때의 해상도**를 넣는다(2자리면 0.01).
 *
 * 🔴 없으면 값이 거의 안 변할 때(pH 7.9994~8.0001 처럼 센서 잡음만 있는 경우) 축이
 *    0.00025 단위까지 확대된다. 두 가지가 동시에 깨진다 — 눈금 글자 "7.99925" 가 40dp
 *    축 칸을 넘겨 잘리고, **값 바는 셋 다 "8.00" 이라고 말하는데 그래프만 큰 변화가
 *    있는 것처럼 출렁인다.** 읽을 수 없는 자리까지 확대하지 않는다.
 */
export function trendYScale(values: number[], minStep = 0): YScale {
  const usable = values.filter((v) => Number.isFinite(v));

  // 그릴 값이 없으면 축만 세운다. 호출하는 쪽이 이미 막고 있지만(`hasData`)
  // 여기서 NaN 이 새면 차트가 통째로 안 그려진다.
  if (usable.length === 0) {
    return { base: 0, step: 1, range: CHART_SECTIONS, digits: 0 };
  }

  const lo = Math.min(...usable);
  const hi = Math.max(...usable);

  // 🔴 값이 전부 같으면 나눌 폭이 없다(센서가 멈춰 25.00 만 오는 경우).
  //    폭을 0으로 두면 간격이 0이 되고 선이 축 바닥에 눌러붙어 **데이터가 없는 화면과
  //    똑같이 보인다.** 값 크기에 비례한 폭을 임의로 준다.
  const span = hi - lo || Math.max(Math.abs(hi) * 0.02, 0.1);

  // 후보를 minStep 언저리에서부터 만든 뒤 그 아래를 버린다. 둘 다 해야 한다 —
  // 만들기만 하면 더 작은 후보가 섞여 들고, 버리기만 하면 폭이 아주 좁을 때
  // 남는 후보가 하나도 없다.
  const candidates = stepCandidates(
    Math.max(span / CHART_SECTIONS, minStep),
    false,
  ).filter((s) => s >= minStep - 1e-9);

  const step = pickStep(
    candidates,
    (s) => Math.ceil(hi / s) - Math.floor(lo / s) <= CHART_SECTIONS,
  );

  const lowest = Math.floor(lo / step);
  const spare = Math.max(CHART_SECTIONS - (Math.ceil(hi / step) - lowest), 0);

  // 남는 칸의 절반을 아래에 준다. 위쪽 여백은 점 위에 붙는 값 라벨이 쓴다.
  const digits = decimalsFor(step);
  const base = Number(((lowest - Math.floor(spare / 2)) * step).toFixed(digits));

  return { base, step, range: step * CHART_SECTIONS, digits };
}

/**
 * 활동량처럼 **0에서 시작하는 막대**의 y축.
 *
 * 🔴 base 는 언제나 0 이다. 막대는 길이로 크기를 말하므로 바닥을 잘라내면 그림이
 *    거짓말을 한다(20과 40이 두 배가 아니라 열 배로 보인다). 연속선과 달리 여기서
 *    `trendYScale` 을 쓰면 안 되는 이유다.
 *
 * 🔴 상한은 데이터를 따라 움직인다. 예전에는 100 으로 고정이었는데, `activity_level` 의
 *    변환 기준이 아직 미정이라(DB 의 옛 행은 0~9) **값이 작으면 막대가 안 보이고
 *    100을 넘으면 잘려 나갔다.**
 *
 * @param fullScale 값이 전부 0일 때 보여줄 범위. 그 지표가 의도한 전체 폭이다.
 */
export function barYScale(values: number[], fullScale = 100): YScale {
  const usable = values.filter((v) => Number.isFinite(v));
  const hi = Math.max(0, ...usable);

  // 전부 0이면 나눌 폭이 없다. 의도한 전체 범위를 그대로 세워 "0에 붙어 있다" 를 보여준다.
  if (hi <= 0) {
    const step = fullScale / CHART_SECTIONS;
    return { base: 0, step, range: fullScale, digits: decimalsFor(step) };
  }

  // 정수 간격만 쓴다 — 활동량은 INT 라 "2.5%" 눈금이 없는 정밀도를 있는 것처럼 보이게 한다.
  const step = pickStep(
    stepCandidates(hi / CHART_SECTIONS, true),
    (s) => Math.ceil(hi / s) <= CHART_SECTIONS,
  );

  return { base: 0, step, range: step * CHART_SECTIONS, digits: decimalsFor(step) };
}

/** 아래에서 위로 눈금 글자. gifted-charts 의 `yAxisLabelTexts` 가 이 순서를 받는다. */
export function yAxisTexts(scale: YScale): string[] {
  return Array.from({ length: CHART_SECTIONS + 1 }, (_, i) =>
    (scale.base + scale.step * i).toFixed(scale.digits),
  );
}
