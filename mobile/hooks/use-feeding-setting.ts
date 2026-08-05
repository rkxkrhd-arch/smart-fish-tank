import { useCallback, useEffect, useState } from "react";

import {
  FeedingSetting,
  getFeedingSetting,
  updateFeedingSetting,
} from "@/lib/api/feed";

type Session = { userId: number; tankId: number };

export type FeedingSettingState = {
  /** 서버에 저장된 설정. 아직 못 받았으면 `null`. */
  setting: FeedingSetting | null;
  loading: boolean;
  /**
   * 못 받아왔다 — **"설정한 적 없다" 와 섞으면 안 된다.**
   *
   * PUT 이 전체 교체라, 못 받아온 상태에서 저장하면 시각·급여량을 화면 기본값으로
   * 덮어쓴다. 사용자가 정해 둔 값이 조용히 18:00 · 0.5g 으로 바뀐다.
   */
  loadFailed: boolean;
  /**
   * 지금 날아가 있는 요청의 **종류**. 없으면 `null`.
   *
   * 🔴 `busy` 하나로는 부족해서 나눴다. 토글과 저장 버튼이 같은 훅을 쓰기 때문에
   *    `busy` 만 보면 **토글을 눌렀는데 아래 급여 카드가 통째로 잠기고 저장 버튼이
   *    스피너로 바뀐다.** 사용자에겐 누르지도 않은 곳이 리로딩되는 것으로 보인다.
   *    스피너·흐리게 같은 <b>시각 표시는 자기 요청일 때만</b> 켠다.
   */
  pending: "save" | "active" | null;
  /** 요청이 날아가 있나. **경합 방지용**이다 — 시각 표시에는 `pending` 을 쓴다. */
  busy: boolean;
  /**
   * 서버에서 다시 읽는다.
   *
   * 🔴 **홈처럼 계속 살아 있는 화면은 이걸 불러야 한다.** 탭 화면은 언마운트되지 않아
   *    다른 화면에서 바뀐 값이 저절로 반영되지 않는다 — 수동 제어에서 끈 급여가
   *    홈에서는 계속 켜진 것처럼 보인다.
   */
  reload: () => Promise<void>;
  /** 시각·급여량 저장. `active` 는 지금 값을 유지한다. 실패하면 `null`. */
  save: (input: { feedTime: string; amountG: number }) => Promise<FeedingSetting | null>;
  /**
   * 자동 급여 on/off.
   *
   * 시각이나 급여량이 없으면 **켤 수 없다** — 전체 교체라 보낼 값이 없고, 임의로 지어내면
   * 사용자가 고른 적 없는 시각에 사료가 나간다. 그때는 `false` 를 돌려준다.
   */
  setActive: (value: boolean) => Promise<boolean>;
};

/**
 * 급여 설정 1건을 화면 두 곳이 함께 쓴다.
 *
 * "급여 자동제어" 토글은 **자동 제어 카드**에 있고 시각·급여량 입력은 **급여 카드**에 있다.
 * 두 곳이 각자 불러오면 한쪽에서 저장한 값이 다른 쪽에 반영되지 않아
 * **같은 화면의 두 줄이 서로 다른 설정을 말하는** 상태가 된다.
 */
export function useFeedingSetting(session: Session | null): FeedingSettingState {
  const [setting, setSetting] = useState<FeedingSetting | null>(null);
  const [loading, setLoading] = useState(true);
  const [loadFailed, setLoadFailed] = useState(false);
  const [pending, setPending] = useState<"save" | "active" | null>(null);

  const busy = pending !== null;

  /**
   * 조회 결과를 상태에 반영한다.
   *
   * 실패했을 때 **이전 값을 지우지 않는다.** 지우면 화면이 빈 값으로 깜빡였다가 돌아오는데,
   * 그 사이 저장을 누르면 서버 값을 화면 기본값으로 덮어쓴다(PUT 이 전체 교체다).
   */
  const apply = useCallback((next: FeedingSetting | null) => {
    if (next === null) {
      setLoadFailed(true);
    } else {
      setSetting(next);
      setLoadFailed(false);
    }
    setLoading(false);
  }, []);

  const reload = useCallback(async () => {
    if (session === null) return;
    apply(await getFeedingSetting(session.userId, session.tankId));
  }, [session, apply]);

  useEffect(() => {
    if (session === null) return;
    let cancelled = false;

    (async () => {
      const next = await getFeedingSetting(session.userId, session.tankId);
      // 화면을 떠난 뒤 늦게 온 응답을 반영하지 않는다.
      if (!cancelled) apply(next);
    })();

    return () => {
      cancelled = true;
    };
  }, [session, apply]);

  const save = useCallback(
    async (input: { feedTime: string; amountG: number }) => {
      if (session === null || busy || loadFailed) return null;

      setPending("save");
      const saved = await updateFeedingSetting(session.userId, session.tankId, {
        ...input,
        // 저장 버튼은 시각·급여량만 다룬다. 자동 급여 여부는 토글이 소유하므로
        // 여기서 바꾸지 않는다 — 전체 교체라 명시적으로 현재 값을 실어 보내야 한다.
        active: setting?.active ?? false,
      });
      setPending(null);

      // 서버가 돌려준 값으로 맞춘다. 보낸 값과 다를 수 있다(반올림 등).
      if (saved !== null) setSetting(saved);
      return saved;
    },
    [session, setting, busy, loadFailed],
  );

  /**
   * 자동 급여 on/off.
   *
   * 화면을 먼저 바꾸고 실패하면 되돌린다 — 응답을 기다렸다 바꾸면 눌러도 반응이 없어 보인다.
   */
  const setActive = useCallback(
    async (value: boolean) => {
      if (session === null || busy || loadFailed || setting === null) return false;

      // 전체 교체라 시각·급여량이 있어야 보낼 수 있다. 없으면 켤 방법이 없다.
      if (setting.feedTime === null || setting.amountG === null) return false;

      const before = setting;
      setSetting({ ...setting, active: value });
      setPending("active");

      const saved = await updateFeedingSetting(session.userId, session.tankId, {
        feedTime: setting.feedTime,
        amountG: setting.amountG,
        active: value,
      });

      setPending(null);

      if (saved === null) {
        setSetting(before);
        return false;
      }

      setSetting(saved);
      return true;
    },
    [session, setting, busy, loadFailed],
  );

  return { setting, loading, loadFailed, pending, busy, reload, save, setActive };
}
