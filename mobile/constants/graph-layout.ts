export const SCREEN_PADDING = 32;
export const CARD_PADDING = 28;
export const Y_AXIS_WIDTH = 40;

export const POINT_SPACING = 46;
export const BAR_WIDTH = 18;

export const X_AXIS_HEIGHT = 40;

const MIN_PLOT_HEIGHT = 60;

export function chartHeights(totalHeight: number) {
  const plotHeight = Math.max(totalHeight - X_AXIS_HEIGHT, MIN_PLOT_HEIGHT);
  return { plotHeight };
}
