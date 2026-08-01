import * as SplashScreen from "expo-splash-screen";

let hidden = false;

/**
 * 네이티브 스플래시를 내린다. 여러 번 불러도 한 번만 실행된다.
 *
 * 목적지 화면(홈·온보딩)이 처음 그려진 뒤에 부른다.
 * app/index.tsx에서 "목적지를 정한 시점"에 내리면,
 * 화면이 그려지기까지의 틈(홈 기준 약 50ms~1초)에 빈 화면이 보인다.
 */
export function hideSplash() {
  if (hidden) return;
  hidden = true;
  SplashScreen.hideAsync();
}
