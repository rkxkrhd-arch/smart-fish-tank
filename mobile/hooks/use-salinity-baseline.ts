import { useCallback, useEffect, useState } from "react";

import {
  SalinityBaseline,
  getSalinityBaseline,
  updateSalinityBaseline,
} from "@/lib/api/salinity";

type Session = { userId: number; tankId: number };

export type SalinityBaselineState = {
  /**
   * 서버에 저장된 기준 염도. 아직 못 받았으면 `null`.
   *
   * 🔴 받아온 객체의 **세 값이 모두 `null` 인 경우와 다르다** — 그건 "아직 정한 적 없다" 이고
   *    이쪽은 "아직 못 물어봤거나 실패했다" 다. 화면 문구가 갈린다.
   */
  baseline: SalinityBaseline | null;
  loading: boolean;
  /**
   * 못 받아왔다.
   *
   * ⚠️ 자동제어·급여와 달리 **저장을 막지 않는다.** 저 둘은 PUT 이 전체 교체라 현재 값을
   *    모르면 남의 필드를 덮어쓰지만, 여기는 보내는 값이 `sg` 하나뿐이라 덮어쓸 것이
   *    없다(서버도 `tank_setting` 의 다른 컬럼을 건드리지 않는다). 조회 실패 때문에
   *    저장까지 막으면 사용자가 잰 값을 넣을 방법이 사라진다.
   */
  loadFailed: boolean;
  /** 저장이 날아가 있나. 버튼 잠금·스피너에 함께 쓴다(이 카드에 요청이 한 종류뿐이다). */
  saving: boolean;
  reload: () => Promise<void>;
  /** 비중을 저장한다. 실패하면 `null`. */
  save: (sg: number) => Promise<SalinityBaseline | null>;
};

/**
 * 기준 염도 1건.
 *
 * <h2>이 값이 무엇인가</h2>
 *
 * 하드웨어에 **염도 센서가 없다.** 백엔드가 수위 변화에서 염도를 역산하는데, 그 계산의
 * 출발점이 사용자가 비중계로 직접 잰 이 기준값이다. 물을 갈거나 소금을 더하면 바뀌므로
 * 고칠 수 있어야 한다 — 예전에는 온보딩에서 한 번 넣으면 고칠 경로가 없었다.
 *
 * <h2>저장해도 기기로 나가지 않는다</h2>
 *
 * 급여·자동제어는 저장 뒤 MQTT 로 발행하지만 여기는 발행할 곳이 없다(펌웨어는 염도를
 * 모르고 `control/config` 계약에 그 키가 없다). 대신 서버가 기준값을 캐시하지 않아
 * **다음 telemetry(5초 주기)부터 새 기준으로 계산된다.**
 */
export function useSalinityBaseline(session: Session | null): SalinityBaselineState {
  const [baseline, setBaseline] = useState<SalinityBaseline | null>(null);
  const [loading, setLoading] = useState(true);
  const [loadFailed, setLoadFailed] = useState(false);
  const [saving, setSaving] = useState(false);

  /**
   * 조회 결과를 상태에 반영한다.
   *
   * 실패했을 때 **이전 값을 지우지 않는다.** 지우면 화면이 "아직 기준값이 없어요" 로
   * 깜빡였다가 돌아오는데, 사용자에겐 저장해 둔 값이 사라진 것으로 보인다.
   */
  const apply = useCallback((next: SalinityBaseline | null) => {
    if (next === null) {
      setLoadFailed(true);
    } else {
      setBaseline(next);
      setLoadFailed(false);
    }
    setLoading(false);
  }, []);

  const reload = useCallback(async () => {
    if (session === null) return;
    apply(await getSalinityBaseline(session.userId, session.tankId));
  }, [session, apply]);

  useEffect(() => {
    if (session === null) return;
    let cancelled = false;

    (async () => {
      const next = await getSalinityBaseline(session.userId, session.tankId);
      // 화면을 떠난 뒤 늦게 온 응답을 반영하지 않는다.
      if (!cancelled) apply(next);
    })();

    return () => {
      cancelled = true;
    };
  }, [session, apply]);

  /**
   * 저장.
   *
   * 🔴 낙관적으로 화면을 먼저 바꾸지 않는다. 자동제어 토글과 다른 점이다 — 저장된 SG 는
   *    ppt 왕복 환산을 거쳐 **보낸 값과 마지막 자리가 다를 수 있고**, `ppt`·`baselineAt` 은
   *    서버만 안다. 미리 채우면 잠깐 동안 화면이 DB 에 없는 값을 보여준다.
   *    누른 티는 버튼 스피너가 낸다.
   */
  const save = useCallback(
    async (sg: number) => {
      if (session === null || saving) return null;

      setSaving(true);
      const saved = await updateSalinityBaseline(session.userId, session.tankId, sg);
      setSaving(false);

      if (saved !== null) {
        setBaseline(saved);
        // 저장이 됐으면 서버와 통한 것이다. 이전 조회 실패 표시를 남겨 둘 이유가 없다.
        setLoadFailed(false);
      }

      return saved;
    },
    [session, saving],
  );

  return { baseline, loading, loadFailed, saving, reload, save };
}
