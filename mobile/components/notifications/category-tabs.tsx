import { StyleSheet } from "react-native";

import { TabBar } from "@/components/tab-bar";

/**
 * 알림 카테고리 필터 탭(전체·수온·pH·…).
 *
 * 모양은 공통 {@link TabBar} 가 정한다 — 그래프 탭과 같은 언어
 * (선택 = 검은 배경 + 흰 글자)를 쓰기 위해서다(S15P11E205-275).
 * 탭 수가 화면 폭보다 많아질 수 있는 곳이라 가로 스크롤을 쓴다.
 */
export function NotificationCategoryTabs<T extends string>({
  tabs,
  active,
  onChange,
}: {
  tabs: { id: T; label: string }[];
  active: T;
  onChange: (id: T) => void;
}) {
  return (
    <TabBar
      tabs={tabs}
      active={active}
      onChange={onChange}
      scrollable
      style={styles.tabs}
    />
  );
}

const styles = StyleSheet.create({
  tabs: {
    marginBottom: 12,
  },
});
