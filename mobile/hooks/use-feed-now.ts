import { useCallback, useEffect, useRef, useState } from "react";

import {
  FeedCommandStatus,
  FeedNowResult,
  feedNow,
  getFeedCommandStatus,
} from "@/lib/api/feed";

type Session = { userId: number; tankId: number };

/**
 * 급여 버튼을 누른 뒤 **결과가 나올 때까지**의 상태 (S15P11E205-271).
 *
 * ```
 * idle       아무 일도 없다 (모달 닫힘)
 * sending    POST 가 날아가 있다
 * waiting    기기가 급여 중 — 결과를 폴링한다
 * success    사료가 나왔다
 * failed     기기가 실패를 보고했다 · 명령이 거부됐다 · 발행이 확실히 실패했다
 * timeout    기다림을 포기했다 — <b>실패가 아니다</b>
 * ```
 *
 * 🔴 `timeout` 을 `failed` 로 합치지 마라. 둘은 사용자가 해야 할 일이 다르다.
 *    실패는 원인을 알려 줄 수 있지만(사료 없음·급여기 응답 없음), 타임아웃은
 *    **급여가 됐는지 안 됐는지 우리가 모른다**는 뜻이다. "실패했어요" 라고 쓰면
 *    사용자가 다시 누르고 **사료가 두 번 나간다.**
 */
export type FeedPhase = "idle" | "sending" | "waiting" | "success" | "failed" | "timeout";

export type FeedNowState = {
  phase: FeedPhase;
  /** 화면에 띄울 제목·본문. `idle` 이면 빈 문자열이다. */
  title: string;
  message: string;
  /** 급여 중인지 — 버튼을 잠그는 쪽이 이걸 본다. */
  busy: boolean;
  /** 급여를 시작한다. 이미 진행 중이면 아무 일도 하지 않는다. */
  start: (session: Session) => void;
  /** 모달을 닫는다. 진행 중이어도 닫을 수 있다 — 폴링은 그때 멈춘다. */
  dismiss: () => void;
};

/**
 * 결과를 얼마나 자주 물어보나.
 *
 * 급여는 서보가 한 바퀴 도는 정도라 보통 2~3초다. 1초면 사용자가 기다린다는 느낌 없이
 * 결과를 받고, 그보다 잦게 물어도 기기가 더 빨리 답하지는 않는다.
 */
const POLL_INTERVAL_MS = 1000;

/**
 * 얼마나 기다리다 포기하나.
 *
 * 🔴 이 값이 "급여 실패" 를 정하는 것이 아니다. **기다림을 접는 시점**일 뿐이다.
 *    서버는 결과가 안 오면 끝까지 `null` 로 둔다 — 없는 사실을 지어내지 않는다.
 *
 * 15초는 넉넉한 쪽으로 잡았다. 짧게 잡아 "확인할 수 없어요" 를 자주 띄우면 사용자가
 * 다시 누르고, 그때 사료가 두 번 나간다. 기다리게 하는 편이 안전하다.
 */
const POLL_TIMEOUT_MS = 15000;

/**
 * 지금 급여 → 결과 확인까지를 한 덩어리로 들고 있는 훅.
 *
 * <h2>왜 컴포넌트 밖으로 뺐나</h2>
 *
 * 폴링에는 **타이머 정리**가 붙는다. 화면을 벗어났는데 타이머가 살아 있으면 언마운트된
 * 컴포넌트에 `setState` 를 하고, 그 경고는 원인을 찾기 어렵다. 정리 규칙을 한 곳에 모아
 * 두면 화면 코드는 `phase` 만 보면 된다.
 *
 * <h2>🔴 거부된 명령은 폴링하지 않는다</h2>
 *
 * `rejectReason` 이 있으면 기기까지 가지도 않았다는 뜻이라 **결과가 영원히 오지 않는다.**
 * 그대로 폴링하면 15초를 기다렸다가 "확인할 수 없어요" 를 띄우는데, 이유는 이미 알고 있다.
 */
export function useFeedNow(): FeedNowState {
  const [phase, setPhase] = useState<FeedPhase>("idle");
  const [title, setTitle] = useState("");
  const [message, setMessage] = useState("");

  /**
   * 진행 중인 급여의 세대 번호.
   *
   * 🔴 이게 없으면 **취소한 급여의 결과가 다음 급여 위에 뜬다.** 모달을 닫아도 이미
   *    떠 있는 `getFeedCommandStatus` 요청은 돌아오고, 그 응답이 새 급여의 상태를 덮어쓴다.
   *    폴링을 시작할 때 번호를 올리고, 응답을 반영하기 전에 번호가 그대로인지 확인한다.
   */
  const runId = useRef(0);
  const timer = useRef<ReturnType<typeof setTimeout> | null>(null);

  const clearTimer = useCallback(() => {
    if (timer.current !== null) {
      clearTimeout(timer.current);
      timer.current = null;
    }
  }, []);

  // 언마운트 정리. 화면을 벗어나면 폴링을 멈춘다 —
  // runId 를 올려 이미 떠 있는 응답도 무시되게 한다.
  useEffect(() => {
    return () => {
      runId.current += 1;
      clearTimer();
    };
  }, [clearTimer]);

  const dismiss = useCallback(() => {
    runId.current += 1;
    clearTimer();
    setPhase("idle");
    setTitle("");
    setMessage("");
  }, [clearTimer]);

  const start = useCallback(
    (session: Session) => {
      // 진행 중이면 무시한다. 연타로 사료가 두 번 나가는 것을 막는 마지막 관문이다.
      if (phase === "sending" || phase === "waiting") return;

      const myRun = runId.current + 1;
      runId.current = myRun;
      clearTimer();

      setPhase("sending");
      setTitle("급여를 보내는 중이에요");
      setMessage("");

      void (async () => {
        const result = await feedNow(session.userId, session.tankId);
        if (runId.current !== myRun) return;

        if (result === null) {
          finish("failed", "급여 요청을 보내지 못했어요",
            "네트워크 상태를 확인하고 다시 시도해주세요.");
          return;
        }

        const rejected = describeRejection(result);
        if (rejected !== null) {
          // 기기까지 가지 않았다. 폴링해 봐야 결과가 영원히 오지 않는다.
          finish("failed", rejected[0], rejected[1]);
          return;
        }

        setPhase("waiting");
        setTitle("급여하는 중이에요");
        setMessage(
          result.amountG === null
            ? "기기가 사료를 내보내고 있어요."
            : `${result.amountG}g 을 내보내고 있어요.`,
        );

        poll(session, result.commandId, myRun, Date.now() + POLL_TIMEOUT_MS);
      })();

      function finish(next: FeedPhase, nextTitle: string, nextMessage: string) {
        if (runId.current !== myRun) return;
        clearTimer();
        setPhase(next);
        setTitle(nextTitle);
        setMessage(nextMessage);
      }

      function poll(
        current: Session,
        commandId: number,
        run: number,
        deadline: number,
      ) {
        timer.current = setTimeout(() => {
          void (async () => {
            if (runId.current !== run) return;

            const status = await getFeedCommandStatus(
              current.userId, current.tankId, commandId);
            if (runId.current !== run) return;

            // 🔴 `?? null` 이 필요하다. 옛 서버에는 이 필드가 아예 없어서 `undefined` 로
            //    오고, `=== null` 검사만 하면 그게 "결과가 왔다" 로 통과한다.
            if (status !== null && (status.executionResult ?? null) !== null) {
              const [nextTitle, nextMessage] = describeExecution(status);
              finish(status.executionResult === "SUCCESS" ? "success" : "failed",
                nextTitle, nextMessage);
              return;
            }

            // 여기 오는 경우가 둘이다 — 조회가 실패했거나(status === null),
            // 조회는 됐는데 결과가 아직인 경우다. 🔴 둘 다 **계속 기다린다.**
            // 조회 실패를 급여 실패로 옮기면 회선이 한 번 끊겼을 때 성공한 급여가
            // 실패로 보이고, 사용자가 다시 눌러 사료가 두 번 나간다.
            if (Date.now() >= deadline) {
              finish("timeout", "급여 결과를 확인하지 못했어요",
                "기기 응답이 없어요. 사료가 나왔는지 직접 확인해주세요.\n\n"
                + "확실하지 않다면 다시 누르지 말고 알림함을 봐주세요 — "
                + "급여가 됐다면 기록이 남아 있어요.");
              return;
            }

            poll(current, commandId, run, deadline);
          })();
        }, POLL_INTERVAL_MS);
      }
    },
    [phase, clearTimer],
  );

  return {
    phase,
    title,
    message,
    busy: phase === "sending" || phase === "waiting",
    start,
    dismiss,
  };
}

/**
 * 명령이 기기까지 가지 못한 경우의 문구. 갈 수 있었으면 `null`.
 *
 * 🔴 `PENDING` 은 실패가 아니다. QoS 1 이라 예외가 났어도 브로커에는 도착했을 수 있다 —
 *    "모른다" 를 정직하게 표현한 값이다(백엔드 `FeedController` 주석). 실패로 다루면
 *    사용자가 다시 눌러 **사료가 두 번 나간다.** 그래서 폴링으로 넘긴다.
 */
function describeRejection(result: FeedNowResult): [string, string] | null {
  // 서버가 사람이 읽을 문장으로 준다(급여량 미저장 등). 그대로 보여준다.
  if (result.rejectReason) {
    return ["급여하지 못했어요", result.rejectReason];
  }

  if (result.dispatchStatus === "FAILED") {
    return [
      "급여기에 연결할 수 없어요",
      "장치 전원과 네트워크를 확인한 뒤 다시 시도해주세요.",
    ];
  }

  return null;
}

/** 기기가 보고한 결과의 문구. */
function describeExecution(status: FeedCommandStatus): [string, string] {
  if (status.executionResult === "SUCCESS") {
    return ["급여를 마쳤어요", "사료가 정상적으로 나왔어요."];
  }

  return ["급여하지 못했어요", reasonText(status.executionReason)];
}

/**
 * 기기가 준 `reason` 을 사람이 읽을 문장으로.
 *
 * 🔴 **모르는 값이 와도 죽지 않는다.** 펌웨어가 새 사유를 추가하는 것은 우리 배포와
 *    무관하게 일어난다. 목록에 없으면 일반 문구로 떨어뜨리고, 원문은 괄호로 남긴다 —
 *    사용자에게는 의미가 없지만 문의가 들어왔을 때 그 문자열이 유일한 단서다.
 *    (HW 에 사유 목록을 요청해 뒀다 — 답이 오면 여기 case 를 늘린다)
 */
function reasonText(reason: string | null): string {
  switch (reason) {
    case "SCHEDULE_NOT_CONFIGURED":
      return "급여량이 기기에 저장되지 않았어요. 급여량을 저장한 뒤 다시 시도해주세요.";
    case null:
    case "":
      return "기기가 급여를 끝내지 못했어요. 사료가 남아 있는지 확인해주세요.";
    default:
      return `기기가 급여를 끝내지 못했어요. 사료가 남아 있는지 확인해주세요.\n(${reason})`;
  }
}
