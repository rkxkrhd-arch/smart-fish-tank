import { Pressable, StyleSheet, View } from "react-native";

import { Text } from "@/components/text";
import { colors } from "@/constants/theme";

/**
 * x축 시각을 눌렀을 때 **그 라벨 바로 위**에 뜨는 작은 값 말풍선.
 *
 * ## 🔴 왜 RN `Modal` 이 아닌가
 *
 * `Modal` 은 안드로이드에서 **자기 창을 새로 연다.** 그 창이 상태바를 포함하는지가
 * `statusBarTranslucent` 와 기기에 따라 갈리는데, 우리는 라벨 위치를
 * `measureInWindow`(앱 창 기준)로 재서 쓰므로 두 좌표계가 어긋나면 말풍선이
 * 상태바 높이만큼 밀린다. 화면 안 절대배치 오버레이는 그 문제가 아예 없다.
 *
 * ## 🔴 좌표는 padding 없는 컨테이너 기준이어야 한다
 *
 * RN 의 절대배치는 부모의 **padding 안쪽**을 원점으로 삼는데 `measureInWindow` 는
 * 바깥 테두리를 준다. 그래서 이 오버레이는 padding 이 없는 최상위 View 에 얹고,
 * 화면 여백은 그 안쪽 View 가 갖는다(`graph.tsx` 의 `root` / `screen`).
 */

export type PopoverRow = { label: string; value: string; valueColor?: string };

/** 말풍선 폭. 고정이라 화면 끝에서 접히는 계산을 재지 않고 할 수 있다. */
const BUBBLE_WIDTH = 138;

/** 화면 좌우 끝에서 최소한 이만큼은 띄운다. */
const EDGE = 8;

const POINTER_WIDTH = 12;
const POINTER_HEIGHT = 6;

/** 꼬리 끝과 라벨 글자 사이. */
const GAP = 4;

export function PointPopover({
  anchor,
  bounds,
  title,
  rows,
  onDismiss,
}: {
  /** 누른 라벨의 위치. x 는 라벨 **가운데**, y 는 라벨 **위쪽** 끝이다 */
  anchor: { x: number; y: number };
  /** 이 오버레이가 덮는 영역의 크기. 아래에서부터 띄우는 데 쓴다 */
  bounds: { width: number; height: number };
  /** 머리에 쓸 시각("8/5 21:00") */
  title?: string;
  rows: PopoverRow[];
  onDismiss: () => void;
}) {
  // 라벨 가운데에 맞추되 화면 밖으로 나가지 않게 접는다. 좁은 화면에서 맨 끝
  // 시각을 누르면 그대로는 절반이 잘려 나간다.
  const left = Math.min(
    Math.max(anchor.x - BUBBLE_WIDTH / 2, EDGE),
    Math.max(bounds.width - BUBBLE_WIDTH - EDGE, EDGE),
  );

  // 높이를 모른 채 라벨 위에 세우려면 아래쪽을 고정해야 한다. `top` 으로 하면
  // 말풍선을 한 번 그려 재고 다시 배치해야 해서 뜨는 순간 한 프레임 튄다.
  const pointerBottom = bounds.height - anchor.y + GAP;

  return (
    <View style={StyleSheet.absoluteFill}>
      {/* 다른 곳을 누르면 사라진다. 말풍선보다 **뒤에** 깔려야 말풍선 자체를 눌렀을 때
          닫히지 않는다. */}
      <Pressable
        style={StyleSheet.absoluteFill}
        onPress={onDismiss}
        accessibilityRole="button"
        accessibilityLabel="값 닫기"
      />

      <View style={[styles.bubble, { left, bottom: pointerBottom + POINTER_HEIGHT }]}>
        {!!title && (
          <Text style={styles.title} numberOfLines={1}>
            {title}
          </Text>
        )}

        {rows.map((row) => (
          <View key={row.label} style={styles.row}>
            <Text style={styles.rowLabel} numberOfLines={1}>
              {row.label}
            </Text>
            <Text
              style={[styles.rowValue, row.valueColor ? { color: row.valueColor } : null]}
              numberOfLines={1}
            >
              {row.value}
            </Text>
          </View>
        ))}
      </View>

      {/* 꼬리는 말풍선이 아니라 **누른 라벨** 쪽에 붙는다. 화면 끝에서 말풍선이 접히면
          둘의 가운데가 어긋나는데, 그때 가리켜야 하는 건 라벨이다. */}
      <View
        style={[
          styles.pointer,
          { left: anchor.x - POINTER_WIDTH / 2, bottom: pointerBottom },
        ]}
      />
    </View>
  );
}

const styles = StyleSheet.create({
  /*
   * 검은 말풍선이다. 뒤에 눈금선·그래프 선이 지나가는 자리라 흰 배경 + 얇은 테두리로는
   * 글자와 선이 섞여 읽힌다. 화면에서 유일하게 검게 채운 면이라 "지금 뜬 것" 으로 읽힌다.
   */
  bubble: {
    position: "absolute",
    width: BUBBLE_WIDTH,

    backgroundColor: colors.text,
    borderRadius: 10,
    paddingHorizontal: 10,
    paddingVertical: 8,
    gap: 3,
  },

  title: {
    fontSize: 10,
    fontFamily: "Pretendard-SemiBold",
    color: "rgba(255,255,255,0.65)",
    marginBottom: 1,
  },

  row: {
    flexDirection: "row",
    alignItems: "center",
    justifyContent: "space-between",
    gap: 8,
  },

  rowLabel: {
    fontSize: 11,
    fontFamily: "Pretendard-Medium",
    color: "rgba(255,255,255,0.65)",
  },

  rowValue: {
    fontSize: 12,
    fontFamily: "Pretendard-Bold",
    color: colors.white,
  },

  // 아래를 향한 삼각형. 테두리 트릭이라 배경색은 borderTopColor 로 준다.
  pointer: {
    position: "absolute",
    width: 0,
    height: 0,
    borderLeftWidth: POINTER_WIDTH / 2,
    borderRightWidth: POINTER_WIDTH / 2,
    borderTopWidth: POINTER_HEIGHT,
    borderLeftColor: "transparent",
    borderRightColor: "transparent",
    borderTopColor: colors.text,
  },
});
