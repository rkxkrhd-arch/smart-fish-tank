import DateTimePicker from "@react-native-community/datetimepicker";
import { useState } from "react";
import { Modal, Platform, Pressable, StyleSheet, View } from "react-native";
import { useSafeAreaInsets } from "react-native-safe-area-context";

import { Text } from "@/components/text";
import { colors } from "@/constants/theme";

/**
 * 급여 예약 시각을 굴려서 고르는 시간 선택기.
 *
 * <h2>휠은 OS 것을 쓴다</h2>
 *
 * 한때 이 파일에 ScrollView 로 만든 휠이 있었다. 스냅·무한 회전·픽셀 정렬을 직접 맞췄고
 * 전부 어딘가 어긋났다 — 터치가 잘 안 먹고, 감속이 뻑뻑하고, 화면 배율에 따라 선택 띠가
 * 숫자를 잘랐다. 관성 스크롤과 스냅은 **OS 가 프레임 단위로 하는 일**이라 JS 이벤트
 * (`onScrollEndDrag`·`onMomentumScrollEnd`)로 뒤쫓아 고쳐 쓰는 방식으로는 따라잡을 수 없다.
 *
 * 그래서 두 플랫폼 모두 네이티브 스피너를 띄운다. 굴리는 느낌·터치 판정은 OS 몫이고
 * 우리는 값만 받는다.
 *
 * <h2>플랫폼별로 띄우는 방식이 다르다</h2>
 *
 * - **안드로이드**: `display="spinner"` 가 시·분 휠이 든 **다이얼로그를 OS 가 직접** 띄운다.
 *   확인·취소 버튼도 다이얼로그에 붙어 있어서 우리가 그릴 게 없다. 시스템이 띄우는
 *   창이라 하단 내비게이션 바에 가리지도 않는다.
 * - **iOS**: 스피너가 다이얼로그 없이 **화면 안에 그대로 박히는** 뷰다. 그래서 우리가
 *   바텀시트를 씌우고 확인·취소를 붙인다.
 *
 * 🔴 두 갈래는 `Platform.OS` 로 갈리고 이 값은 실행 중에 바뀌지 않는다 — 훅 순서가
 *    흔들릴 일이 없어서 컴포넌트를 통째로 나눠도 안전하다.
 */
export function TimePickerModal(props: {
  visible: boolean;
  /** 현재 저장(또는 선택)된 시각. 날짜 부분은 쓰지 않는다. */
  value: Date;
  onConfirm: (next: Date) => void;
  onClose: () => void;
}) {
  return Platform.OS === "ios" ? (
    <IosTimePicker {...props} />
  ) : (
    <AndroidTimePicker {...props} />
  );
}

/**
 * 안드로이드. OS 다이얼로그라 우리 `Modal` 로 감싸지 않는다.
 *
 * 🔴 `visible` 이 false 면 **아무것도 렌더하지 않는다.** 이 컴포넌트는 화면에 붙는 순간
 *    다이얼로그를 띄우는 명령에 가깝다 — 붙여둔 채 숨길 수 있는 뷰가 아니다.
 */
function AndroidTimePicker({
  visible,
  value,
  onConfirm,
  onClose,
}: {
  visible: boolean;
  value: Date;
  onConfirm: (next: Date) => void;
  onClose: () => void;
}) {
  if (!visible) return null;

  return (
    <DateTimePicker
      value={value}
      mode="time"
      // 🔴 "spinner" 여야 굴리는 휠이 나온다. 기본값("default")은 시계판을 찍는
      //    다이얼이라 시각을 바꾸려면 바늘을 끌어야 한다.
      display="spinner"
      // 화면 표기·서버 형식이 모두 24시간제라 여기도 맞춘다(오전/오후 칸이 생기지 않는다).
      is24Hour
      onChange={(event, selected) => {
        // 확인이든 취소든 다이얼로그는 닫힌다. 먼저 내려야 같은 자리에서 다시 열 수 있다.
        onClose();

        // "set" 만 확인이다. 취소·뒤로가기는 "dismissed" 로 오고, 그때 `selected` 는
        // 굴려둔 값이 그대로 실려 오기도 한다 — 타입을 안 보면 취소가 저장이 된다.
        if (event.type === "set" && selected) onConfirm(selected);
      }}
    />
  );
}

/** iOS. 스피너가 화면에 박히는 뷰라 바텀시트를 우리가 씌운다. */
function IosTimePicker({
  visible,
  value,
  onConfirm,
  onClose,
}: {
  visible: boolean;
  value: Date;
  onConfirm: (next: Date) => void;
  onClose: () => void;
}) {
  return (
    <Modal visible={visible} transparent animationType="fade" onRequestClose={onClose}>
      {/* 🔴 굴리는 중인 값(초안)은 이 안의 Sheet 가 들고 있다. RN Modal 은 닫혀 있는
          동안 자식을 렌더하지 않으므로, 열 때마다 Sheet 가 새로 마운트되며 `value` 에서
          다시 시작한다. 초안을 바깥으로 올리면 취소하고 다시 열었을 때 지난번에 굴려둔
          값이 남아 있어, 저장된 시각과 스피너가 어긋난 채로 열린다. */}
      <IosSheet value={value} onConfirm={onConfirm} onClose={onClose} />
    </Modal>
  );
}

function IosSheet({
  value,
  onConfirm,
  onClose,
}: {
  value: Date;
  onConfirm: (next: Date) => void;
  onClose: () => void;
}) {
  const [draft, setDraft] = useState(value);

  // 시트가 화면 맨 아래에 붙는다. 홈 인디케이터 자리를 비켜주지 않으면 확인·취소가
  // 그 위에 깔린다.
  const insets = useSafeAreaInsets();

  return (
    <Pressable style={styles.backdrop} onPress={onClose}>
      <Pressable
        style={[styles.sheet, { paddingBottom: insets.bottom + 16 }]}
        onPress={(e) => e.stopPropagation()}
      >
        <Text style={styles.title}>급여 예약 시간</Text>
        <Text style={styles.sub}>매일 이 시각에 자동 급여합니다.</Text>

        <DateTimePicker
          value={draft}
          mode="time"
          display="spinner"
          // 🔴 로케일을 고정해 24시간제로 만든다. 기기 로케일에 맡기면 한국에서는
          //    오전/오후 칸이 붙는데, 버튼과 저장 안내는 "18:00" 이라 표기가 갈린다.
          locale="en_GB"
          // iOS 스피너는 굴릴 때마다 값을 준다. 확인을 누르기 전까지는 초안일 뿐이다.
          onChange={(_event, selected) => {
            if (selected) setDraft(selected);
          }}
        />

        <View style={styles.actions}>
          <Pressable style={[styles.btn, styles.cancelBtn]} onPress={onClose}>
            <Text style={styles.cancelBtnText}>취소</Text>
          </Pressable>

          <Pressable
            style={[styles.btn, styles.confirmBtn]}
            onPress={() => {
              onConfirm(draft);
              onClose();
            }}
          >
            <Text style={styles.confirmBtnText}>확인</Text>
          </Pressable>
        </View>
      </Pressable>
    </Pressable>
  );
}

const styles = StyleSheet.create({
  backdrop: {
    flex: 1,
    backgroundColor: "rgba(0, 0, 0, 0.45)",
    justifyContent: "flex-end",
  },

  sheet: {
    backgroundColor: colors.bg,
    borderTopLeftRadius: 20,
    borderTopRightRadius: 20,
    paddingHorizontal: 16,
    paddingTop: 16,
    // paddingBottom 은 시스템 바 높이에 따라 달라서 컴포넌트에서 준다.
  },

  title: {
    fontSize: 16,
    fontFamily: "Pretendard-Bold",
    color: colors.text,
  },

  sub: {
    fontSize: 12,
    fontFamily: "Pretendard-Medium",
    color: colors.textMuted,
    marginTop: 4,
  },

  actions: {
    flexDirection: "row",
    gap: 8,
    marginTop: 8,
  },

  btn: {
    flex: 1,
    borderRadius: 12,
    alignItems: "center",
    justifyContent: "center",
    paddingVertical: 14,
    minHeight: 48,
  },

  cancelBtn: {
    borderWidth: 1,
    borderColor: colors.border,
  },

  cancelBtnText: {
    fontSize: 14,
    fontFamily: "Pretendard-SemiBold",
    color: colors.textSubtle,
  },

  confirmBtn: {
    backgroundColor: colors.text,
  },

  confirmBtnText: {
    fontSize: 14,
    fontFamily: "Pretendard-SemiBold",
    color: colors.white,
  },
});
