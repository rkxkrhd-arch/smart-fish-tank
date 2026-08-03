const BASE_URL = process.env.EXPO_PUBLIC_API_BASE_URL;

// 스플래시에서 이 요청을 기다리는 동안 앱이 멈춘 것처럼 보인다.
// 발표장 네트워크가 느릴 수 있으니 짧게 끊고 넘어간다.
const DEFAULT_TIMEOUT_MS = 2000;

/**
 * 요청이 왜 실패했는지 구분한다. 부르는 쪽에서 처리가 달라지기 때문이다.
 *
 * 특히 not-found와 unreachable을 섞으면 안 된다.
 * 서버가 "그런 사용자 없다"고 답한 것과, 서버가 아예 대답을 못 한 것은
 * 완전히 다른 상황이다. 전자는 저장된 user_id를 지워야 하지만
 * 후자는 그냥 넘어가야 한다.
 */
export type ApiFailureReason =
  | "not-found" // 404 — 서버가 없다고 명확히 답함
  | "unauthorized" // 401·403 — 권한 문제
  | "server-error" // 5xx
  | "bad-response" // 200인데 본문이 예상과 다름
  | "timeout" // 제한 시간 안에 응답 없음
  | "unreachable"; // 연결 자체가 안 됨 (네트워크·주소 오류)

export type ApiResult<T> =
  | { ok: true; data: T }
  | { ok: false; reason: ApiFailureReason; status?: number };

/** 서버 응답 봉투. 실제 데이터는 data 안에 들어있다. */
type Envelope<T> = {
  success: boolean;
  data: T;
};

type RequestOptions = {
  timeoutMs?: number;
  /**
   * 요청마다 붙일 헤더.
   *
   * 인증이 없는 프로젝트라 사용자 식별에 X-User-Id 헤더를 쓴다.
   * 본문에 넣으면 서버가 무시하고, 빠뜨리면 400이 난다.
   */
  headers?: Record<string, string>;
};

async function request<T>(
  method: "GET" | "POST" | "PUT" | "PATCH" | "DELETE",
  path: string,
  body?: unknown,
  options?: RequestOptions,
): Promise<ApiResult<T>> {
  if (!BASE_URL) {
    console.warn(
      "EXPO_PUBLIC_API_BASE_URL이 설정되지 않았습니다. .env를 확인해주세요.",
    );
    return { ok: false, reason: "unreachable" };
  }

  // fetch는 기본적으로 무한정 기다린다. 직접 끊어줘야 한다.
  const controller = new AbortController();
  const timeoutMs = options?.timeoutMs ?? DEFAULT_TIMEOUT_MS;
  const timer = setTimeout(() => controller.abort(), timeoutMs);

  try {
    const response = await fetch(`${BASE_URL}${path}`, {
      method,
      headers: {
        ...(body ? { "Content-Type": "application/json" } : {}),
        ...options?.headers,
      },
      body: body ? JSON.stringify(body) : undefined,
      signal: controller.signal,
    });

    if (!response.ok) {
      return { ok: false, reason: statusToReason(response.status), status: response.status };
    }

    // 204처럼 본문이 없는 응답은 데이터 없이 성공으로 본다.
    const text = await response.text();
    if (!text) {
      return { ok: true, data: undefined as T };
    }

    const parsed = JSON.parse(text) as Envelope<T> | T;

    // { success, data } 봉투를 여기서 벗긴다.
    // 화면 코드가 result.data.data 같은 걸 쓰지 않도록.
    if (isEnvelope<T>(parsed)) {
      if (!parsed.success) {
        return { ok: false, reason: "bad-response", status: response.status };
      }
      return { ok: true, data: parsed.data };
    }

    return { ok: true, data: parsed };
  } catch (error) {
    // abort로 끊긴 것과 진짜 네트워크 오류를 구분한다.
    if (error instanceof Error && error.name === "AbortError") {
      return { ok: false, reason: "timeout" };
    }
    if (error instanceof SyntaxError) {
      return { ok: false, reason: "bad-response" };
    }
    return { ok: false, reason: "unreachable" };
  } finally {
    clearTimeout(timer);
  }
}

function statusToReason(status: number): ApiFailureReason {
  if (status === 404) return "not-found";
  if (status === 401 || status === 403) return "unauthorized";
  if (status >= 500) return "server-error";
  return "bad-response";
}

function isEnvelope<T>(value: unknown): value is Envelope<T> {
  return (
    typeof value === "object" &&
    value !== null &&
    "success" in value &&
    "data" in value
  );
}

export function apiGet<T>(path: string, options?: RequestOptions) {
  return request<T>("GET", path, undefined, options);
}

export function apiPost<T>(path: string, body?: unknown, options?: RequestOptions) {
  return request<T>("POST", path, body, options);
}

export function apiPut<T>(path: string, body?: unknown, options?: RequestOptions) {
  return request<T>("PUT", path, body, options);
}

/** 부분 수정. 보낸 항목만 바뀐다 — 생략한 필드는 서버가 건드리지 않는다. */
export function apiPatch<T>(path: string, body?: unknown, options?: RequestOptions) {
  return request<T>("PATCH", path, body, options);
}

export function apiDelete<T>(path: string, options?: RequestOptions) {
  return request<T>("DELETE", path, undefined, options);
}
