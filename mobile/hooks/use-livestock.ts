import { useFocusEffect } from "expo-router";
import { useCallback, useState } from "react";

import { getLivestock, Livestock } from "@/lib/api/livestock";
import { getMyTankId, getUserId } from "@/lib/storage";

type State = {
  /** 아직 못 받았으면 null. 로딩과 실패를 구분하려고 failed를 따로 둔다. */
  items: Livestock[] | null;
  failed: boolean;
};

/**
 * 내 어항 생물 목록.
 *
 * 더보기 카드와 내 어항 정보 화면이 같은 데이터를 쓴다.
 * 화면에 들어올 때마다 다시 받는다 — 다른 화면에서 어종을 고치고 돌아올 수 있어서다.
 */
export function useLivestock() {
  const [state, setState] = useState<State>({ items: null, failed: false });

  const load = useCallback(async () => {
    const [userId, tankId] = await Promise.all([getUserId(), getMyTankId()]);

    // 온보딩을 마쳤으면 둘 다 있다. 없으면 조회할 대상이 없는 것이다.
    if (userId === null || tankId === null) {
      setState({ items: null, failed: true });
      return;
    }

    const result = await getLivestock(userId, tankId);
    setState(
      result.ok
        ? { items: result.items, failed: false }
        : { items: null, failed: true },
    );
  }, []);

  useFocusEffect(
    useCallback(() => {
      let cancelled = false;

      (async () => {
        if (!cancelled) await load();
      })();

      return () => {
        cancelled = true;
      };
    }, [load]),
  );

  const items = state.items;

  return {
    items,
    failed: state.failed,
    loading: items === null && !state.failed,
    totalCount: (items ?? []).reduce((sum, item) => sum + item.quantity, 0),
    speciesCount: (items ?? []).length,
    reload: load,
  };
}
