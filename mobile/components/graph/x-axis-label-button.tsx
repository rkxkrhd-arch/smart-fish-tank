import { useRef } from "react";
import { Pressable, StyleSheet, StyleProp, View, ViewStyle } from "react-native";

import { Text } from "@/components/text";
import { colors } from "@/constants/theme";

/**
 * 눌린 라벨이 **화면 어디에** 있었는지. 값 말풍선을 그 위에 띄우는 데 쓴다.
 *
 * 🔴 창(window) 기준이다. 차트가 자기 안에 가로 ScrollView 를 들고 있어서
 *    (gifted-charts 는 그 스크롤 위치를 밖으로 안 내준다) 인덱스만으로는 x 를 계산할 수 없다.
 *    누르는 순간 자기 자신을 재는 것이 스크롤 상태와 무관한 유일한 방법이다.
 */
export type LabelAnchor = {
  x: number;
  y: number;
  width: number;
  height: number;
};

/**
 * 누를 수 있는 x축 라벨 (S15P11E205-276).
 *
 * gifted-charts 의 항목별 `labelComponent` 자리에 들어간다. 그 자리는 라벨 한 칸 크기의
 * **절대 배치 컨테이너**(폭 = `spacing`)라, 여기서는 그 칸을 채우기만 하면 된다.
 *
 * ## 🔴 왜 그래프가 아니라 라벨을 누르나
 *
 * 차트는 가로 ScrollView 안에 있다. 그래프 면을 누르는 방식(`pointerConfig`)은 누른 채
 * 끌기를 가져가므로 **가로 스크롤과 정면으로 부딪힌다** — 넘기려고 밀면 값만 따라다닌다.
 * 축 라벨의 짧은 탭은 스크롤 제스처와 겹치지 않는다.
 *
 * 🔴 라벨이 비어 있어도(`label` 이 "") 누를 수 있게 둔다. 화면에 글자가 없는 칸이라도
 *    그 시간대의 값은 있고, 누를 수 있는 칸이 띄엄띄엄하면 어디를 눌러야 하는지 알 수 없다.
 */
export function XAxisLabelButton({
  label,
  isAnchor = false,
  selected,
  onPress,
  style,
}: {
  label: string;
  isAnchor?: boolean;
  selected: boolean;
  /**
   * 눌렸을 때. 라벨이 그때 화면 어디에 있었는지를 같이 준다 — 못 재면 `null` 이고,
   * 그때는 말풍선 없이 선택만 된다(그래프 위 강조는 그대로 보인다).
   */
  onPress: (anchor: LabelAnchor | null) => void;
  /**
   * 직접 배치하는 차트(암모니아)가 자리를 잡아 주기 위한 통로.
   * gifted-charts 쪽은 컨테이너가 이미 자리를 잡아 줘서 넘기지 않는다.
   */
  style?: StyleProp<ViewStyle>;
}) {
  const ref = useRef<View>(null);

  function handlePress() {
    const node = ref.current;
    if (!node) return onPress(null);

    // measureInWindow 는 콜백으로 돌아온다. 이 시점의 좌표라 스크롤 중이면 어긋날 수
    // 있지만, 탭은 스크롤이 멈춘 뒤에 들어온다.
    node.measureInWindow((x, y, width, height) =>
      onPress({ x, y, width, height }),
    );
  }

  return (
    <Pressable
      ref={ref}
      style={[styles.button, style]}
      onPress={handlePress}
      // 라벨 칸은 높이가 18dp 뿐이라 그대로면 손가락으로 맞추기 어렵다.
      // 위아래로만 넓힌다 — 좌우로 넓히면 옆 칸의 영역과 겹친다.
      hitSlop={{ top: 8, bottom: 12 }}
    >
      <Text
        style={[
          styles.label,
          isAnchor && styles.anchor,
          selected && styles.selected,
        ]}
        numberOfLines={1}
      >
        {label}
      </Text>
    </Pressable>
  );
}

const styles = StyleSheet.create({
  button: {
    flex: 1,
    alignItems: "center",
    justifyContent: "center",
  },

  // 축 글자는 전부 굵게 간다 — 10dp 라 얇으면 그래프 선에 묻힌다.
  label: {
    fontSize: 10,
    fontFamily: "Pretendard-Bold",
    color: colors.text,
    textAlign: "center",
  },

  // 눈금이 되는 칸(정시·자정)은 한 단계 더 굵다. 기본이 Bold 로 올라온 만큼
  // 여기도 같이 올려야 눈금과 사잇값의 층이 남는다 — 둘 다 Bold 면 축이 평평해진다.
  anchor: {
    fontFamily: "Pretendard-ExtraBold",
  },

  // 🔴 고른 칸은 **색만** 바꾼다. 굵기를 여기서 다시 정하면 뒤에 오는 이 규칙이
  //    anchor 의 ExtraBold 를 덮어써서, 눈금 칸을 고르는 순간 글자가 오히려 얇아진다.
  selected: {
    color: colors.chartLine,
  },
});
