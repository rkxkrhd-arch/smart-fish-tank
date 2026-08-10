import { useCallback, useEffect, useState } from "react";

import {
  DeviceControl,
  DeviceType,
  getDeviceControls,
  toUpdatePayload,
  updateDeviceControls,
} from "@/lib/api/devices";

type Session = { userId: number; tankId: number };

export type DeviceControlState = {
  /** 서버가 준 장치 3칸. 아직 못 받았으면 `null`. */
  devices: DeviceControl[] | null;
  loading: boolean;
  /**
   * 못 받아왔다 — **"자동제어가 다 꺼져 있다" 와 절대 섞으면 안 된다.**
   *
   * 실패를 "전부 꺼짐" 으로 그리면 사용자가 켜져 있는 자동제어를 꺼진 줄 알고
   * 다시 켠다. 그 PUT 은 전체 교체라 **다른 두 장치의 설정까지 화면의 거짓값으로 덮는다.**
   */
  failed: boolean;
  /** 저장이 날아가 있는 동안 토글을 잠근다. */
  busy: boolean;
  reload: () => Promise<void>;
  /** 장치 하나의 자동제어를 켜고 끈다. 나머지 두 값은 현재 상태를 그대로 보낸다. */
  setAuto: (device: DeviceType, value: boolean) => Promise<boolean>;
};

/**
 * 장치 자동제어 상태를 홈·수동제어 두 화면이 함께 쓴다.
 *
 * <h2>왜 훅으로 두나</h2>
 *
 * 홈은 읽기만 하고 수동 제어는 쓰기까지 하는데, 값의 모양과 "실패 ≠ 꺼짐" 규칙이 같다.
 * 각 화면이 따로 부르면 그 규칙이 두 벌이 된다.
 *
 * <h2>저장은 전체 교체다</h2>
 *
 * `PUT /devices` 는 세 값을 모두 요구한다. 그래서 토글 하나를 눌러도 **나머지 두 개의
 * 현재 값을 실어 보내야** 하고, 현재 값을 모르는 상태(`failed`)에서는 저장하면 안 된다.
 */
export function useDeviceControl(session: Session | null): DeviceControlState {
  const [devices, setDevices] = useState<DeviceControl[] | null>(null);
  const [loading, setLoading] = useState(true);
  const [failed, setFailed] = useState(false);
  const [busy, setBusy] = useState(false);

  /**
   * 조회 결과를 상태에 반영한다.
   *
   * 실패했을 때 **이전 값을 지우지 않는다.** 지우면 화면이 빈 칸으로 깜빡였다가 돌아오는데,
   * 그 사이 사용자가 토글을 누르면 잘못된 값이 저장된다.
   */
  const apply = useCallback((next: DeviceControl[] | null) => {
    if (next === null) {
      setFailed(true);
    } else {
      setDevices(next);
      setFailed(false);
    }
    setLoading(false);
  }, []);

  const load = useCallback(async () => {
    if (session === null) return;
    apply(await getDeviceControls(session.userId, session.tankId));
  }, [session, apply]);

  useEffect(() => {
    if (session === null) return;
    let cancelled = false;

    (async () => {
      const next = await getDeviceControls(session.userId, session.tankId);
      // 화면을 떠난 뒤 늦게 온 응답을 반영하지 않는다.
      if (!cancelled) apply(next);
    })();

    return () => {
      cancelled = true;
    };
  }, [session, apply]);

  /**
   * 토글 저장.
   *
   * 화면을 먼저 바꾸고 실패하면 되돌린다 — 하드웨어 왕복이 있어 응답을 기다렸다 바꾸면
   * 눌러도 반응이 없는 것처럼 보인다.
   *
   * 🔴 `autoEnabled` 만 낙관적으로 바꾼다. `power` 는 건드리지 않는다 — 실제 전원은
   *    기기가 `device/*` 로 알려 줄 때까지 바뀌지 않고, 여기서 미리 켜면
   *    "켰는데 안 도는" 상태를 화면이 "돌고 있음" 이라고 거짓말하게 된다.
   */
  const setAuto = useCallback(
    async (device: DeviceType, value: boolean) => {
      if (session === null || devices === null || busy) return false;
      // 현재 값을 모르는 상태다. 저장하면 나머지 두 장치를 화면의 거짓값으로 덮는다.
      if (failed) return false;

      const before = devices;
      const optimistic = devices.map((d) =>
        d.device === device ? { ...d, autoEnabled: value } : d,
      );

      setDevices(optimistic);
      setBusy(true);

      const saved = await updateDeviceControls(
        session.userId,
        session.tankId,
        toUpdatePayload(optimistic),
      );

      setBusy(false);

      if (saved === null) {
        setDevices(before);
        return false;
      }

      // 서버가 다시 조회해 준 값으로 맞춘다 — power 가 여기서 최신이 된다.
      setDevices(saved);
      return true;
    },
    [session, devices, busy, failed],
  );

  return { devices, loading, failed, busy, reload: load, setAuto };
}
