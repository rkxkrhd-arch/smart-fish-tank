import { StyleSheet } from "react-native";

import { TabBar } from "@/components/tab-bar";
import { MetricId } from "@/constants/graph-metrics";

/**
 * 그래프 지표 탭(수온·pH·암모니아·활동량).
 *
 * 모양은 공통 {@link TabBar} 가 정한다 — 시간/일 토글·알림 카테고리 탭과
 * 같은 언어(선택 = 검은 배경 + 흰 글자)를 쓰기 위해서다(S15P11E205-275).
 * 이 파일에는 "지표 탭은 가로폭을 균등하게 나눈다"는 배치 결정만 남는다.
 */
export function GraphTabs({
  tabs,
  active,
  onChange,
}: {
  tabs: { id: MetricId; label: string }[];
  active: MetricId;
  onChange: (id: MetricId) => void;
}) {
  return (
    <TabBar
      tabs={tabs}
      active={active}
      onChange={onChange}
      stretch
      style={styles.tabs}
    />
  );
}

const styles = StyleSheet.create({
  tabs: {
    marginBottom: 12,
  },
});
