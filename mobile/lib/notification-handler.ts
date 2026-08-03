import * as Notifications from "expo-notifications";
import { useRouter } from "expo-router";
import { useEffect, useRef } from "react";
import { Platform } from "react-native";

import { useAppEntry } from "./app-entry";

/**
 * 앱이 켜져 있을 때도 알림 배너를 띄운다.
 *
 * 이걸 설정하지 않으면 포그라운드에서 온 알림은 조용히 무시된다.
 * 사용자가 앱을 보고 있는 중에 경보가 와도 아무것도 안 뜬다.
 */
Notifications.setNotificationHandler({
  handleNotification: async () => ({
    shouldShowBanner: true,
    shouldShowList: true,
    shouldPlaySound: true,
    shouldSetBadge: false,
  }),
});

/**
 * 안드로이드 알림 채널.
 *
 * 채널 중요도가 낮으면 배너가 화면 위로 안 뜨고 상태바에만 조용히 쌓인다.
 * 경보 알림이라 HIGH 로 둔다.
 */
export async function setupNotificationChannel() {
  if (Platform.OS !== "android") return;

  try {
    await Notifications.setNotificationChannelAsync("default", {
      name: "어항 경보",
      importance: Notifications.AndroidImportance.HIGH,
      vibrationPattern: [0, 250, 250, 250],
    });
  } catch (error) {
    console.warn("알림 채널을 만들지 못했습니다.", error);
  }
}

/**
 * 알림을 탭했을 때 해당 화면으로 보낸다.
 *
 * 앱이 켜져 있을 때 탭한 경우와, 꺼져 있다가 알림으로 실행된 경우를 모두 처리한다.
 * useLastNotificationResponse 가 둘 다 돌려준다.
 */
export function useNotificationRouting() {
  const router = useRouter();
  const response = Notifications.useLastNotificationResponse();
  const entry = useAppEntry();

  // 같은 알림으로 두 번 이동하지 않게 처리한 것을 기억해둔다.
  const handled = useRef<string | null>(null);

  useEffect(() => {
    if (!response) return;

    // 홈이 그려지기 전에 보내면 안 된다. 스플래시가 안 내려가고,
    // 뒤늦게 도착하는 app/index.tsx 의 홈 redirect 가 이 화면을 덮어쓴다.
    // 이 판정을 handled 표시보다 먼저 해야 한다 — 먼저 표시해버리면
    // 홈이 그려진 뒤 다시 들어와도 "이미 처리함"으로 걸러져 영영 안 열린다.
    if (entry === null) return;

    // 등록 전(온보딩)에는 볼 알림도, 조회에 쓸 어항 번호도 없다.
    if (entry === "onboarding") return;

    const id = response.notification.request.identifier;
    if (handled.current === id) return;
    handled.current = id;

    const data = response.notification.request.content.data as
      | Record<string, string>
      | undefined;

    const alertId = data?.alertId;
    const type = data?.type;

    // 이상 행동만 상세 화면이 있다. 나머지는 목록으로 보낸다.
    // 알림 상세 API가 나오면 전 타입을 상세로 보내도록 바꾼다.
    if (type === "BEHAVIOR" && alertId) {
      router.push(`/notifications/${alertId}`);
      return;
    }

    router.push("/notifications");
  }, [response, entry, router]);
}
