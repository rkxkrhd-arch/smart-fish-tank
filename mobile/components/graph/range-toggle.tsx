import { TabBar } from "@/components/tab-bar";
import { RangeId } from "@/constants/graph-metrics";

const OPTIONS: { id: RangeId; label: string }[] = [
  { id: "hour", label: "시간" },
  { id: "day", label: "일" },
];

/**
 * 시간/일 구간 토글.
 *
 * 모양은 공통 {@link TabBar} 가 정한다 — 바로 위 지표 탭과 같은 줄 높이에
 * 있으면서 다른 언어(테두리 알약)를 쓰던 것을 통일했다(S15P11E205-275).
 * 차트 제목 줄에 끼는 자리라 sm 크기를 쓴다.
 */
export function RangeToggle({
  value,
  onChange,
}: {
  value: RangeId;
  onChange: (id: RangeId) => void;
}) {
  return <TabBar tabs={OPTIONS} active={value} onChange={onChange} size="sm" />;
}
