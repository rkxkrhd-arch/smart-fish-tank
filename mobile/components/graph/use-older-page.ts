import { useCallback, useEffect, useRef, useState } from "react";
import { NativeScrollEvent, NativeSyntheticEvent, ScrollView } from "react-native";

import { POINT_SPACING } from "@/constants/graph-layout";

/** 왼쪽 끝에서 이만큼 안쪽이면 "끝에 닿았다" 로 본다. 한 칸 폭이다. */
const REACH_THRESHOLD = POINT_SPACING;

/**
 * 그래프를 왼쪽 끝까지 밀면 더 과거를 받아 오게 한다. 세 차트가 같은 문제를 안고 있어
 * 여기 모았다.
 *
 * ## 🔴 왜 gifted-charts 의 `onStartReached` 를 안 쓰나
 *
 * 그건 `onMomentumScrollEnd` 안에서만 불린다 — 즉 **손가락을 튕겨서(관성)** 끝난 경우만이다.
 * 천천히 끌어서 왼쪽 끝에 대고 놓으면 관성이 없어 영영 안 불린다. `onScroll` 은 두 경우
 * 모두 들어온다.
 *
 * ## 🔴 왜 `scrollToEnd` 를 꺼야 하나
 *
 * gifted-charts 는 `onContentSizeChange` 마다 `scrollToEnd` 를 다시 실행한다. 과거를 앞에
 * 붙이면 콘텐츠 폭이 늘어나므로 **붙일 때마다 화면이 오른쪽 끝(현재)으로 튕겨 나간다.**
 * 그래서 한 번이라도 과거를 받은 뒤에는 꺼야 한다. 첫 진입에서 최신부터 보여주는 동작은
 * 지표·구간을 바꿀 때 차트가 통째로 다시 마운트되므로(`key`) 그대로 살아 있다.
 *
 * ## 🔴 왜 스크롤 위치를 손으로 밀어주나
 *
 * 앞에 N칸이 붙으면 기존 점들이 전부 오른쪽으로 `N × 칸폭` 만큼 이동한다. ScrollView 의
 * 오프셋은 그대로라서, 가만히 두면 **보고 있던 자리가 아니라 방금 붙은 과거가 보인다** —
 * 밀어 놓은 손가락 아래에서 그래프가 통째로 미끄러진다.
 */
export function useOlderPage({
  count,
  canLoadOlder,
  onLoadOlder,
}: {
  /** 지금 그려진 점 개수. 이게 늘어난 만큼이 앞에 붙은 양이다 */
  count: number;
  /** 더 과거가 남아 있는가(`nextCursor != null`) */
  canLoadOlder: boolean;
  onLoadOlder: () => void;
}) {
  const scrollRef = useRef<ScrollView>(null);
  const offsetRef = useRef(0);
  const prevCount = useRef(count);
  const [paged, setPaged] = useState(false);

  useEffect(() => {
    const added = count - prevCount.current;
    prevCount.current = count;

    // 과거를 받기 전이라면 손대지 않는다 — 첫 로딩이나 새로고침으로 늘어난 것이고,
    // 그때는 `scrollToEnd` 가 최신을 보여주는 게 맞다.
    if (!paged || added <= 0) return;

    scrollRef.current?.scrollTo({
      x: offsetRef.current + added * POINT_SPACING,
      animated: false,
    });
  }, [count, paged]);

  const handleScroll = useCallback(
    (e: NativeSyntheticEvent<NativeScrollEvent>) => {
      const x = e.nativeEvent.contentOffset.x;
      offsetRef.current = x;

      if (x > REACH_THRESHOLD || !canLoadOlder) return;

      // 여기는 스크롤 중 계속 불린다. 중복 요청은 스토어가 `olderPending` 으로 막는다.
      setPaged(true);
      onLoadOlder();
    },
    [canLoadOlder, onLoadOlder],
  );

  return {
    scrollRef,
    handleScroll,
    /** 아직 과거를 안 받았을 때만 참. 차트의 `scrollToEnd` 에 그대로 넘긴다 */
    scrollToEnd: !paged,
  };
}
