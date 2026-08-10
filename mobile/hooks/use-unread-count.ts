import * as Notifications from "expo-notifications";
import { useFocusEffect } from "expo-router";
import { useCallback, useEffect, useRef, useState } from "react";
import { AppState } from "react-native";

import { getUnreadCount } from "@/lib/api/alerts";
import { getSensorTankId, getUserId } from "@/lib/storage";

/**
 * 안 읽은 알림 개수. 홈 헤더 종 아이콘 배지에 쓴다.
 *
 * 목록을 부르지 않고 개수만 받는다 — 홈에서 알림 50건을 받아올 이유가 없다.
 * 실패하면 이전 값을 유지한다. 배지는 부가 정보라 못 받았다고 0으로 떨어뜨리면
 * 사용자에게는 "알림이 사라진 것"으로 보인다.
 *
 * ⚠️ 서버 응답 필드는 `count` 다. 이름이 어긋나면 배지가 조용히 안 그려진다 —
 *    lib/api/alerts.ts 의 getUnreadCount 주석 참고.
 *
 * <h2>다시 받아오는 시점이 세 개인 이유</h2>
 *
 * 화면 포커스 하나만 보면 <b>홈에 머무는 동안 푸시를 받아도 숫자가 그대로다.</b>
 * 배너는 떴는데 배지는 2에서 안 움직이는 상태가 되고, 사용자는 둘 중 무엇을 믿어야
 * 할지 알 수 없다. 세 경로가 각각 다른 구멍을 막는다.
 *
 * <pre>
 * 화면 포커스   다른 탭에 갔다 돌아옴 · 알림 목록에서 읽고 돌아옴
 * 푸시 수신     앱을 보고 있는 중에 도착      ← 이게 없으면 홈에서 영원히 안 변한다
 * 앱 재개       백그라운드에서 받고 돌아옴     ← 화면 포커스는 여기서 발생하지 않는다
 * </pre>
 *
 * 🔴 앱 재개(AppState)를 화면 포커스가 대신하지 못한다. 백그라운드 → 포그라운드
 * 전환에서는 네비게이션 포커스가 바뀌지 않아 useFocusEffect 가 돌지 않는다.
 * 실제로 "알림을 받고 앱을 열었는데 배지가 그대로" 가 가장 흔한 경로다.
 */
export function useUnreadCount(): number {
  const [count, setCount] = useState(0);

  // 언마운트 뒤 setState 를 막는다. 리스너가 화면보다 오래 살 수 있다.
  //
  // 🔴 포커스(useFocusEffect)가 아니라 마운트에 묶는다. 포커스 cleanup 은 블러에서
  //    돌기 때문에 거기에 두면 "안 보이는 동안" 이 "죽은 것" 으로 취급된다.
  //    홈은 포커스마다 카메라 WebView 를 리로드해서(camera-feed.tsx) 배지 요청이
  //    늦게 도착하는데, 그 사이 탭을 옮기면 응답이 통째로 버려졌다.
  //    그래프 화면은 목 상수라 네트워크를 안 써서 항상 제때 도착했고, 그래서
  //    "그래프에만 숫자가 보인다" 로 나타났다.
  const alive = useRef(true);

  useEffect(() => {
    alive.current = true;
    return () => {
      alive.current = false;
    };
  }, []);

  const refetch = useCallback(async () => {
    const [userId, tankId] = await Promise.all([getUserId(), getSensorTankId()]);
    if (userId === null || tankId === null) return;

    const result = await getUnreadCount(userId, tankId);
    // null 은 실패다. 0 과 구별해서 이전 값을 지킨다.
    if (alive.current && result !== null) setCount(result);
  }, []);

  // ① 화면 포커스 — 탭 전환·알림 목록에서 읽고 복귀
  useFocusEffect(
    useCallback(() => {
      refetch();
    }, [refetch]),
  );

  // ② 푸시 수신(포그라운드) · ③ 앱 재개
  //
  // useFocusEffect 가 아니라 useEffect 에 둔다. 포커스를 잃어도 리스너는 살아 있어야
  // 하고, 등록·해제가 잦으면 그 사이에 도착한 알림을 놓친다.
  useEffect(() => {
    const received = Notifications.addNotificationReceivedListener(() => {
      refetch();
    });

    const appState = AppState.addEventListener("change", (state) => {
      if (state === "active") {
        refetch();
      }
    });

    return () => {
      received.remove();
      appState.remove();
    };
  }, [refetch]);

  return count;
}
