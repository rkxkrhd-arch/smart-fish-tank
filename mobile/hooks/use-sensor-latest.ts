import { useCallback, useEffect, useRef, useState } from "react";

import { SensorLatest, getLatestSensors } from "@/lib/api/sensors";

type Session = { userId: number; tankId: number };

export type SensorLatestState = {
  /** 서버가 준 센서별 최신값. 아직 못 받았으면 `null`. */
  latest: SensorLatest | null;
  loading: boolean;
  /**
   * 못 받아왔다 — **"센서값이 정상이다" 와 섞으면 안 된다.**
   *
   * 실패를 정상으로 그리면 서버가 죽어 있는 동안 화면이 "이상 없음" 이라고 말한다.
   * 화면은 그때 값을 지우지 말고 배지를 "모름" 으로 두어야 한다.
   */
  failed: boolean;
  reload: () => Promise<void>;
};

/**
 * 센서 최신값. **MQTT 를 트리거로 쓰고 값은 REST 로 받는다.**
 *
 * <h2>왜 이 구조인가</h2>
 *
 * 앱은 telemetry 를 MQTT 로 직접 구독하지만 그 페이로드에 **염도가 없다** —
 * 하드웨어에 염도 센서가 없어서 서버가 수위 접점 두 개로 역산하는 값이기 때문이다.
 * 판정 등급(`stage`)도 마찬가지로 서버가 도감·접점 기준으로 정한다.
 *
 * 🔴 **그 계산을 앱에서 다시 구현하지 마라.** 접점 높이·기준 염도·판정 임계값이 전부
 *    서버에 있고, 한 벌 더 만들면 화면과 푸시가 서로 다른 등급을 말하게 된다.
 *
 * <p>그래서 웹소켓을 새로 놓지 않았다. 실시간 채널은 이미 MQTT 하나로 충분하고,
 * 거기서 오는 것은 **"새 값이 나왔다" 는 신호**로만 쓴다. 신호를 받으면 이 훅이
 * 파생값까지 붙은 완성된 값을 REST 로 한 번 더 받아온다.
 *
 * <pre>
 * MQTT telemetry 도착  →  tick 이 바뀐다  →  GET /sensors/latest  →  화면 갱신
 * (5초 주기)                                  (염도·stage 포함)
 * </pre>
 *
 * @param tick 값이 바뀔 때마다 다시 읽는다. telemetry 의 `measuredAt` 을 넘기면
 *             MQTT 주기(5초)로 갱신된다. `null` 이면 최초 1회만 읽는다
 */
export function useSensorLatest(
  session: Session | null,
  tick?: string | null,
): SensorLatestState {
  const [latest, setLatest] = useState<SensorLatest | null>(null);
  const [loading, setLoading] = useState(true);
  const [failed, setFailed] = useState(false);

  /**
   * 요청이 날아가 있는 동안 새 tick 이 와도 겹쳐 쏘지 않는다.
   *
   * 🔴 서버가 느려지면 5초마다 요청이 쌓여 **응답이 도착하는 순서가 뒤바뀐다** —
   *    늦게 출발한 요청이 먼저 도착하면 화면이 과거 값으로 되돌아간다.
   *    state 가 아니라 ref 인 이유는 이 판정이 렌더와 무관해서다.
   */
  const inFlight = useRef(false);

  /**
   * 조회 결과를 반영한다.
   *
   * 실패했을 때 **이전 값을 지우지 않는다.** 지우면 5초마다 값이 깜빡이고,
   * 사용자에겐 센서가 꺼졌다 켜졌다 하는 것으로 보인다.
   */
  const apply = useCallback((next: SensorLatest | null) => {
    if (next === null) {
      setFailed(true);
    } else {
      setLatest(next);
      setFailed(false);
    }
    setLoading(false);
  }, []);

  const reload = useCallback(async () => {
    if (session === null || inFlight.current) return;

    inFlight.current = true;
    try {
      apply(await getLatestSensors(session.userId, session.tankId));
    } finally {
      inFlight.current = false;
    }
  }, [session, apply]);

  useEffect(() => {
    if (session === null) return;
    let cancelled = false;

    (async () => {
      if (inFlight.current) return;

      inFlight.current = true;
      try {
        const next = await getLatestSensors(session.userId, session.tankId);
        // 화면을 떠난 뒤 늦게 온 응답을 반영하지 않는다.
        if (!cancelled) apply(next);
      } finally {
        inFlight.current = false;
      }
    })();

    return () => {
      cancelled = true;
    };
    // tick 이 바뀔 때마다 다시 읽는다 — 그게 이 훅의 갱신 주기다.
  }, [session, tick, apply]);

  return { latest, loading, failed, reload };
}
