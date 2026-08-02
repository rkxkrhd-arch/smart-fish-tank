import { useFocusEffect } from "expo-router";
import { useCallback, useState } from "react";

import { getUnreadCount } from "@/lib/api/alerts";
import { getSensorTankId, getUserId } from "@/lib/storage";

/**
 * 안 읽은 알림 개수. 홈 헤더 종 아이콘 배지에 쓴다.
 *
 * 목록을 부르지 않고 개수만 받는다 — 홈에서 알림 50건을 받아올 이유가 없다.
 * 알림 화면에서 읽고 돌아오면 갱신되도록 화면에 들어올 때마다 다시 받는다.
 *
 * 실패하면 0을 돌려준다. 배지는 부가 정보라 못 받았다고 화면에 티를 낼 필요가 없다.
 */
export function useUnreadCount(): number {
  const [count, setCount] = useState(0);

  useFocusEffect(
    useCallback(() => {
      let cancelled = false;

      (async () => {
        const [userId, tankId] = await Promise.all([
          getUserId(),
          getSensorTankId(),
        ]);

        if (userId === null || tankId === null) return;

        const result = await getUnreadCount(userId, tankId);
        if (!cancelled && result !== null) setCount(result);
      })();

      return () => {
        cancelled = true;
      };
    }, []),
  );

  return count;
}
