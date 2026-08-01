import { apiGet, apiPost } from "@/lib/api-client";
import type { UserSession } from "@/lib/storage";

export type NewLivestock = {
  speciesId: number;
  quantity: number;
};

export type CreateUserPayload = {
  salinity: number;
  volumeLiter: number;
  livestock: NewLivestock[];
};

export type CreateUserResult =
  | { ok: true; session: UserSession }
  | { ok: false };

/**
 * 사용자가 존재하는지에 대한 답.
 *
 * unknown 은 "모른다"이지 "없다"가 아니다.
 * 네트워크가 느린 것뿐인데 등록 정보를 지워버리면 안 되므로,
 * 부르는 쪽에서 absent 와 반드시 다르게 처리해야 한다.
 */
export type CheckUserResult =
  | { status: "present"; session: UserSession }
  | { status: "absent" }
  | { status: "unknown" };

/**
 * 온보딩 입력을 저장하고 서버가 발급한 번호들을 받는다.
 *
 * salinity는 서버에서 선택값이지만 앱은 항상 보낸다.
 * tank_setting.baseline_salinity에 저장되며 염분 추정의 기준값으로 쓰인다.
 */
export async function createUser(
  payload: CreateUserPayload,
): Promise<CreateUserResult> {
  const result = await apiPost<UserSession>("/api/v1/users", payload);

  if (!result.ok) {
    console.warn("사용자 등록에 실패했습니다:", result.reason);
    return { ok: false };
  }

  return { ok: true, session: result.data };
}

/**
 * 저장된 user_id가 서버에 아직 살아있는지 확인한다.
 *
 * DB 초기화·재배포로 폰에만 번호가 남는 경우를 걸러낸다.
 * 성공하면 어항 번호도 함께 오므로, 그 사이 번호가 바뀌었어도 따라간다.
 */
export async function checkUser(userId: number): Promise<CheckUserResult> {
  const result = await apiGet<UserSession>(`/api/v1/users/${userId}`);

  if (result.ok) {
    return { status: "present", session: result.data };
  }

  // 서버가 "그런 사용자 없다"고 명확히 답한 경우에만 absent 다.
  // 숫자가 아닌 값을 보내면 404가 아니라 400이 오고, api-client는 그걸
  // bad-response로 분류한다. 저장한 값만 보내니 실무상 안 나지만,
  // 나더라도 어차피 못 쓰는 값이라 함께 지운다.
  if (result.reason === "not-found" || result.reason === "bad-response") {
    return { status: "absent" };
  }

  // timeout·unreachable·server-error 는 서버가 대답을 못 한 것이다.
  // 사용자 잘못이 아니므로 등록 정보를 지우지 않는다.
  return { status: "unknown" };
}
