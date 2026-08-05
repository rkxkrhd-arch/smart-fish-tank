import { apiGet } from "@/lib/api-client";
import { AlertStage } from "@/constants/alert-stage";

/**
 * 현재 사육 중인 종 하나와의 1:1 비교.
 *
 * `reason` 은 서버가 만든 완성된 문장이다. 앱이 자르거나 다시 조립하지 않는다 —
 * 근거가 여러 개면 서버가 한 문단으로 이어 붙여 보낸다.
 */
export type PairwiseCompat = {
  targetName: string;
  stage: AlertStage;
  reason: string;
};

/**
 * 합사 판정 한 건. 서버 `CohabitationResult` 레코드와 필드·값이 같다.
 *
 * ⚠️ `stage` 는 알림·홈 센서 카드와 **같은 표**를 쓴다(`constants/alert-stage.ts`).
 *    합사는 그중 `WARNING` 을 쓰지 않는다 — 서버가 70/40 을 경계로 세 값만 만든다.
 *
 * `score` 는 100 에서 감점한 값이라 **높을수록 좋다.** 화면에서 "합사 적합도" 라고
 * 부르는 이유다(위험도로 부르면 방향이 뒤집힌다).
 *
 * `tips` 는 판정에서 **제외한 항목**과 주의사항이다. 도감에 값이 없어 검사를 건너뛴
 * 경우가 여기 남는다 — 근거를 숨기지 않으려고 서버가 일부러 실어 보낸다.
 */
export type CohabitationResult = {
  stage: AlertStage;
  score: number;
  summary: string;
  pairwise: PairwiseCompat[];
  tips: string[];
};

/**
 * 이 어항에 어종 하나를 넣어도 되는지 묻는다.
 *
 * <h2>한 번에 한 종만 묻는다</h2>
 *
 * 서버 계약이 그렇다(`?speciesId=&quantity=`). 후보가 여럿이면 **종마다 따로** 부른다 —
 * 어떤 종이 걸리는지 알아야 넣을지 말지 정할 수 있고, 한 종이 실패해도 나머지 결과는
 * 보여줄 수 있다.
 *
 * `quantity` 는 **추가로 넣으려는** 마릿수다. 이미 키우고 있는 수는 서버가 어항에서 읽는다.
 *
 * 실패하면 `null` 이다. 사유를 구분하지 않는 이유 — 화면이 할 수 있는 일이
 * "이 카드만 못 받았다고 알리기" 하나뿐이라, 404 와 타임아웃을 갈라도 쓸 데가 없다.
 * 사유는 `console.warn` 으로 남긴다.
 */
export async function getCohabitation(
  userId: number,
  tankId: number,
  speciesId: number,
  quantity: number,
): Promise<CohabitationResult | null> {
  const result = await apiGet<CohabitationResult>(
    `/api/v1/tanks/${tankId}/cohabitation?speciesId=${speciesId}&quantity=${quantity}`,
    { headers: { "X-User-Id": String(userId) }, timeoutMs: 6000 },
  );

  if (!result.ok) {
    console.warn(`합사 판정(종 ${speciesId})을 받지 못했습니다:`, result.reason);
    return null;
  }

  return result.data;
}

/**
 * 판정에 붙는 AI 해설 한 문단.
 *
 * `source` 는 이 문장이 어디서 왔는지다. FE 는 쓰지 않고, 사람이 앱만 보고
 * "모델이 답했다" 와 "모델을 못 불렀다" 를 구별하려고 서버가 실어 보낸다.
 * 폴백 문구도 자연스러운 한국어라 이 필드가 없으면 화면에서 똑같이 보인다.
 *   MODEL    모델이 실제로 답했다
 *   FALLBACK 호출·해석이 실패해 고정 문구가 왔다
 *
 * ⚠️ 그래프 요약과 달리 `NO_DATA` 가 없다. 합사는 빈 어항이어도 후보와 어항 용량만으로
 *    판정이 나오므로 **언제나 설명할 것이 있다.**
 */
export type CohabitAiSummary = {
  tankId: number;
  speciesId: number;
  quantity: number;
  explanation: string;
  source: "MODEL" | "FALLBACK";
};

/**
 * 이 판정을 왜 이렇게 내렸는지 모델에게 설명을 받는다.
 *
 * <h2>🔴 판정과 별개 요청이다</h2>
 *
 * 판정 응답에 이 문장이 끼어 있으면 **모델이 느릴 때 배지도 점수도 안 뜬다.**
 * 규칙 판정은 DB 조회 몇 번이라 즉시 오고, 해설만 나중에 채워져야 한다.
 *
 * 🔴 **timeoutMs 가 판정보다 훨씬 길다.** 서버가 모델을 실제로 부르면 2~5초가 걸린다.
 * 6초로 두면 정상 응답을 우리 쪽에서 먼저 끊어버린다.
 *
 * 서버는 모델을 못 불러도 200 + 고정 문구를 준다. 그래서 여기서 `null` 이 나오는 것은
 * **네트워크·서버 자체의 실패**뿐이다.
 */
export async function getCohabitationAi(
  userId: number,
  tankId: number,
  speciesId: number,
  quantity: number,
): Promise<CohabitAiSummary | null> {
  const result = await apiGet<CohabitAiSummary>(
    `/api/v1/tanks/${tankId}/cohabitation/ai-summary?speciesId=${speciesId}&quantity=${quantity}`,
    { headers: { "X-User-Id": String(userId) }, timeoutMs: 15000 },
  );

  if (!result.ok) {
    console.warn(`합사 해설(종 ${speciesId})을 받지 못했습니다:`, result.reason);
    return null;
  }

  return result.data;
}
