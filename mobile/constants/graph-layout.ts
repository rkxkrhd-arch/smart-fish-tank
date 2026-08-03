export const SCREEN_PADDING = 32;
export const CARD_PADDING = 28;
export const Y_AXIS_WIDTH = 40;

export const POINT_SPACING = 46;
export const BAR_WIDTH = 18;

export const X_AXIS_HEIGHT = 40;

/**
 * gifted-charts 가 x축 라벨 자리로 plot 아래에 추가로 잡는 높이(에뮬레이터 실측 4dp).
 *
 * 직접 그리는 암모니아 차트에서 이걸 빼주지 않으면 축이 그만큼 아래로 내려가
 * 수온·pH 탭과 그래프 틀이 어긋난다.
 */
export const GIFTED_X_AXIS_EXTRA = 4;

const MIN_PLOT_HEIGHT = 60;

export function chartHeights(totalHeight: number) {
  const plotHeight = Math.max(totalHeight - X_AXIS_HEIGHT, MIN_PLOT_HEIGHT);
  return { plotHeight };
}
