import { Redirect } from "expo-router";
import { useEffect, useState } from "react";

import { checkUser } from "@/lib/api/user";
import { clearSession, getUserId, saveSession } from "@/lib/storage";

const ONBOARDING = "/onboarding";
const HOME = "/(tabs)/home";

type Destination = typeof ONBOARDING | typeof HOME;

/**
 * 앱의 진입 지점. 어디로 보낼지만 정하고 자신은 아무것도 그리지 않는다.
 *
 * 판정이 끝날 때까지 네이티브 스플래시를 띄워둔다.
 * 그래야 빈 화면이 잠깐 스쳤다가 목적지가 뜨는 깜빡임이 없다.
 */
export default function Index() {
  const [destination, setDestination] = useState<Destination | null>(null);

  useEffect(() => {
    let cancelled = false;

    (async () => {
      const target = await decideDestination();
      if (!cancelled) setDestination(target);
    })();

    return () => {
      cancelled = true;
    };
  }, []);

  // 스플래시는 여기서 내리지 않는다.
  // 목적지 화면이 실제로 그려진 뒤에 그쪽에서 hideSplash()를 부른다.
  if (!destination) return null;

  return <Redirect href={destination} />;
}

async function decideDestination(): Promise<Destination> {
  const userId = await getUserId();

  // 저장된 번호가 없으면 서버에 물어볼 것도 없다. 아직 등록 전이다.
  if (userId === null) return ONBOARDING;

  const result = await checkUser(userId);

  // 서버가 "그런 사용자 없다"고 답한 경우에만 지운다.
  // DB 초기화·재배포로 폰에만 번호가 남은 상황이다.
  if (result.status === "absent") {
    try {
      await clearSession();
    } catch (error) {
      console.warn("저장된 정보를 지우지 못했습니다.", error);
    }
    return ONBOARDING;
  }

  // 확인에 성공하면 어항 번호를 갱신해둔다.
  // 재배포로 번호가 바뀌었어도 다음 화면들이 최신 값을 쓰게 된다.
  if (result.status === "present") {
    try {
      await saveSession(result.session);
    } catch (error) {
      console.warn("어항 번호를 갱신하지 못했습니다.", error);
    }
  }

  // present는 물론이고 unknown(타임아웃·연결 실패)도 홈으로 보낸다.
  // 네트워크가 느린 것뿐인데 스플래시에서 앱을 붙잡아두면 안 된다.
  return HOME;
}
