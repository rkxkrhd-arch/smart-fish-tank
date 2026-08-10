import { useSyncExternalStore } from "react";

import { hideSplash } from "./splash";

/**
 * 첫 화면(홈·온보딩)이 실제로 그려졌다는 신호.
 *
 * 알림을 탭해 앱을 켠 경우 이 신호를 기다렸다가 알림 화면을 올린다.
 * 기다리지 않으면 세 가지가 깨진다.
 *
 *  - 스플래시가 안 내려간다. hideSplash()는 홈·온보딩에만 있는데
 *    알림 화면이 먼저 뜨면 둘 다 그려지지 않아 스플래시가 화면을 덮은 채로 남는다.
 *  - app/index.tsx가 checkUser 응답을 받은 뒤 홈으로 redirect(=replace)하면서
 *    먼저 올라간 알림 화면을 덮어쓴다.
 *  - 알림 화면 밑에 홈이 없어 뒤로 가기를 누르면 앱이 그대로 종료된다.
 */
type Entry = "home" | "onboarding";

let entry: Entry | null = null;
const listeners = new Set<() => void>();

/**
 * 첫 화면이 그려졌을 때 부른다. 스플래시도 같이 내린다.
 *
 * 한 번만 받고 끝내지 않는다. 온보딩을 마치고 홈으로 넘어가는 경로가 있어서,
 * 첫 값에 고정하면 등록을 끝낸 사용자가 그 세션 내내 알림 탭으로 이동하지 못한다.
 */
export function markAppEntered(destination: Entry) {
  hideSplash();

  if (entry === destination) return;
  entry = destination;

  for (const listener of listeners) listener();
}

function subscribe(listener: () => void) {
  listeners.add(listener);
  return () => {
    listeners.delete(listener);
  };
}

/** 아직 첫 화면이 안 그려졌으면 null. */
export function useAppEntry() {
  return useSyncExternalStore(
    subscribe,
    () => entry,
    () => entry,
  );
}
