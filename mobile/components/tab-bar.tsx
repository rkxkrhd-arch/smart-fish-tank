import {
  ScrollView,
  StyleProp,
  StyleSheet,
  TouchableOpacity,
  View,
  ViewStyle,
} from "react-native";

import { Text } from "@/components/text";
import { colors } from "@/constants/theme";

export type TabItem<T extends string> = { id: T; label: string };

/**
 * 공통 탭바 (S15P11E205-275).
 *
 * 그래프 지표 탭 · 시간/일 토글 · 알림 카테고리 탭이 이걸 쓴다. 셋 다
 * "여러 개 중 하나를 고른다"는 같은 동작인데 모양이 제각각이었다 —
 * 회색 트랙 + 흰 알약, 테두리 알약 + 검정, 개별 알약 + 남색.
 * 같은 동작이 화면마다 다르게 생기면 사용자가 매번 새로 배워야 한다.
 *
 * 통일한 언어는 그래프 지표 탭이 원래 쓰던 **세그먼트 컨트롤**이다:
 * 회색 트랙 안에 살짝 각진(radius 9) 탭들이 붙어 있고, 그중 하나만
 * **검은 배경 + 흰 Bold 글자**로 도드라진다. 트랙이 "고를 수 있는 범위",
 * 검은 칸이 "지금 여기"를 보여줘서 전환이 한눈에 읽힌다.
 *
 * 흰 알약 + 그림자였던 원래 선택 표시는 검정으로 바꿨다. 앱 전체가
 * 무그림자 언어라 그림자가 여기만 떠 보였고, 흰 배경 위 흰 알약은
 * 대비가 약해서 어느 탭이 켜졌는지 멀리서 안 보였다.
 */
export function TabBar<T extends string>({
  tabs,
  active,
  onChange,
  stretch = false,
  scrollable = false,
  size = "md",
  style,
}: {
  tabs: TabItem<T>[];
  active: T;
  onChange: (id: T) => void;
  /** true 면 탭들이 트랙 안에서 가로폭을 균등하게 나눠 가진다(그래프 지표 탭). */
  stretch?: boolean;
  /** 탭이 화면 폭보다 많을 때 트랙째로 가로 스크롤(알림 카테고리 탭). */
  scrollable?: boolean;
  /** sm 은 차트 제목 줄처럼 좁은 자리에 끼는 용도(시간/일 토글). */
  size?: "md" | "sm";
  /** 바깥 여백은 놓이는 화면이 정한다. 트랙 모양은 여기서만 정한다. */
  style?: StyleProp<ViewStyle>;
}) {
  const segments = tabs.map((tab) => {
    const focused = tab.id === active;
    return (
      <TouchableOpacity
        key={tab.id}
        style={[
          styles.tab,
          size === "sm" && styles.tabSm,
          stretch && styles.tabStretch,
          focused && styles.tabActive,
        ]}
        onPress={() => onChange(tab.id)}
        activeOpacity={0.7}
      >
        {/*
          🔴 글자 두 벌을 겹쳐 놓는다. 흐름에 남는 건 항상 Bold 인 투명한
             쪽이라, 어느 탭이 켜져도 칸 폭이 Bold 기준으로 고정된다.
             한 벌만 쓰면서 선택될 때 Bold 로 바꾸면, 폭이 내용에 따라
             잡히는 탭(시간/일·알림)이 누를 때마다 옆으로 밀린다.
        */}
        <Text style={[styles.label, styles.labelActive, styles.sizer]}>
          {tab.label}
        </Text>
        <View style={styles.labelOverlay} pointerEvents="none">
          <Text style={[styles.label, focused && styles.labelActive]}>
            {tab.label}
          </Text>
        </View>
      </TouchableOpacity>
    );
  });

  if (scrollable) {
    return (
      <ScrollView
        horizontal
        showsHorizontalScrollIndicator={false}
        // 🔴 세로 flex 컨테이너 안에 놓이면 ScrollView 가 남는 높이를 전부
        //    가져간다. 그러면 트랙이 화면 끝까지 늘어난다. 내용 높이만 쓰게 못박는다.
        style={[styles.scroll, style]}
        contentContainerStyle={[styles.track, size === "sm" && styles.trackSm]}
      >
        {segments}
      </ScrollView>
    );
  }

  return (
    <View
      style={[
        styles.track,
        size === "sm" && styles.trackSm,
        // 트랙이 부모 폭을 다 먹지 않게 한다. 지표 탭만 폭을 채우고,
        // 시간/일 토글은 글자 두 칸만큼만 차지해야 한다.
        !stretch && styles.trackHug,
        style,
      ]}
    >
      {segments}
    </View>
  );
}

const styles = StyleSheet.create({
  scroll: {
    flexGrow: 0,
  },

  track: {
    flexDirection: "row",
    // 가로 배치라 교차축이 세로다. 기본값 stretch 로 두면 칸이
    // 줄 높이에 맞춰 늘어난다.
    alignItems: "center",
    backgroundColor: colors.offTint,
    borderRadius: 12,
    padding: 4,
    gap: 4,
  },

  trackSm: {
    borderRadius: 10,
    padding: 3,
    gap: 3,
  },

  trackHug: {
    alignSelf: "flex-start",
  },

  tab: {
    paddingHorizontal: 14,
    paddingVertical: 8,
    // 트랙(12)보다 살짝 작게 잡아야 안쪽 여백 4가 균일하게 보인다.
    borderRadius: 9,
    alignItems: "center",
    justifyContent: "center",
  },

  tabSm: {
    paddingHorizontal: 11,
    paddingVertical: 5,
    borderRadius: 7,
  },

  tabStretch: {
    flex: 1,
  },

  tabActive: {
    backgroundColor: colors.text,
  },

  label: {
    fontSize: 13,
    fontFamily: "Pretendard-Medium",
    color: colors.textMuted,
  },

  labelActive: {
    fontFamily: "Pretendard-Bold",
    color: colors.white,
  },

  sizer: {
    opacity: 0,
  },

  labelOverlay: {
    ...StyleSheet.absoluteFillObject,
    alignItems: "center",
    justifyContent: "center",
  },
});
