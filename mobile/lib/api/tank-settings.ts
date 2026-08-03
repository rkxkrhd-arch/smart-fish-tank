import { apiGet, apiPut } from "@/lib/api-client";

/**
 * 어항 자동제어 설정.
 *
 * 네 키가 곧 하드웨어가 받는 설정이다. 서버가 이 값을 MQTT 로 다시 흘려보낸다.
 *
 * ⚠️ PUT 은 전체 교체다. 네 키가 모두 있어야 하고 하나라도 빠지면 400 이다.
 *    부분 갱신을 허용하면 "false" 와 "안 보냄" 이 구분되지 않아, 키가 빠진 요청이
 *    켜 둔 자동제어를 조용히 꺼버린다(백엔드 주석 참조).
 */
export type AutoControlSettings = {
  temperature: boolean;
  ph: boolean;
  ammonia: boolean;
  waterLevel: boolean;
};

export async function getTankSettings(
  userId: number,
  tankId: number,
): Promise<AutoControlSettings | null> {
  const result = await apiGet<{ autoControl: AutoControlSettings }>(
    `/api/v1/tanks/${tankId}/settings`,
    { headers: { "X-User-Id": String(userId) }, timeoutMs: 6000 },
  );

  if (!result.ok) {
    console.warn("자동제어 설정을 받지 못했습니다:", result.reason);
    return null;
  }

  return result.data.autoControl;
}

export async function updateTankSettings(
  userId: number,
  tankId: number,
  autoControl: AutoControlSettings,
): Promise<boolean> {
  const result = await apiPut<{ autoControl: AutoControlSettings }>(
    `/api/v1/tanks/${tankId}/settings`,
    { autoControl },
    { headers: { "X-User-Id": String(userId) }, timeoutMs: 6000 },
  );

  if (!result.ok) {
    console.warn("자동제어 설정을 저장하지 못했습니다:", result.reason);
    return false;
  }

  return true;
}
