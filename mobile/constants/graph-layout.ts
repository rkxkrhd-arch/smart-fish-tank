export const SCREEN_PADDING = 32;

/** 차트 카드의 좌우 여백 합. `graph.tsx` 의 `chartCard.paddingHorizontal × 2` 와 같아야 한다. */
export const CARD_PADDING = 12;
export const Y_AXIS_WIDTH = 40;

export const POINT_SPACING = 46;
export const BAR_WIDTH = 18;

export const X_AXIS_HEIGHT = 40;

/**
 * 차트가 plot **위쪽**에 더 잡는 여백. 최댓값 근처 점의 값 라벨(`26.51°C`)이 잘리지 않게 하는 자리다.
 *
 * 🔴 카드에서 차트 높이를 구할 때 이만큼 빼야 한다. 안 빼면 그린 높이가 카드를 넘겨
 *    `overflow: hidden` 에 **위가 잘린다** — 최상단 y 라벨과 값 라벨이 함께 사라진다.
 */
export const CHART_OVERFLOW_TOP = 26;

/**
 * gifted-charts 가 x축 라벨 자리로 plot 아래에 추가로 잡는 높이(에뮬레이터 실측 4dp).
 *
 * 직접 그리는 암모니아 차트에서 이걸 빼주지 않으면 축이 그만큼 아래로 내려가
 * 수온·pH 탭과 그래프 틀이 어긋난다.
 */
export const GIFTED_X_AXIS_EXTRA = 4;

/**
 * y축을 몇 칸으로 나누는가. **세 차트가 같은 값을 써야** 탭을 옮겨도 눈금이 같은 자리에 온다.
 * 암모니아는 등급이 4개라 이 값과 우연히 같은 게 아니라 같아야 맞다.
 */
export const CHART_SECTIONS = 4;

const MIN_PLOT_HEIGHT = 60;

/**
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
