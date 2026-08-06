import { useEffect, useState } from "react";
import {
  Keyboard,
  Modal,
  Platform,
  Pressable,
  StyleSheet,
  TextInput,
  View,
} from "react-native";
import { useSafeAreaInsets } from "react-native-safe-area-context";

import { Text } from "@/components/text";
import { colors } from "@/constants/theme";

/**
 * 숫자 하나를 받는 바텀시트(급여량·염도).
 *
 * <h2>왜 카드에서 바로 안 치나</h2>
 *
 * 입력칸이 카드 안에 있으면 키보드가 올라올 때 **그 칸이 키보드 밑에 깔린다.**
 * 수동 제어 화면은 세로로 긴 스크롤이라 입력칸이 화면 아래쪽에 있는 경우가 많고,
 * 그때는 자기가 뭘 치고 있는지 보이지 않는다.
 *
 * 시트는 항상 키보드 **바로 위**에 선다. 화면 어디에 있던 칸을 눌렀든 위치가 같아서
 * 가려질 수가 없다.
 *
 * <h2>검사도 여기서 한다</h2>
 *
 * `validate` 가 문구를 주면 시트를 **닫지 않고** 그 자리에 빨간 글씨로 보여준다.
 * 예전처럼 닫은 뒤 `Alert` 로 알리면 사용자가 친 값이 날아가서, 안내를 읽고 나서
 * 처음부터 다시 쳐야 한다.
 */
export function NumberInputModal(props: {
  visible: boolean;
  title: string;
  /** 입력칸 아래 회색 안내(허용 범위 등). */
  hint?: string;
  /** 숫자 뒤에 붙는 단위(개·SG). */
  unit: string;
  value: string;
  maxLength: number;
  /**
   * 소수점이 필요한 값인가. 기본값은 정수만 받는 `number-pad` 다.
   *
   * 🔴 키보드는 `validate` 와 **짝이 맞아야 한다.** 정수만 통과시키는 칸에 소수점 키를
   *    띄우면 사용자는 찍을 수 있는 점을 찍고 나서야 빨간 글씨로 거절당한다.
   */
  decimal?: boolean;
  /** 통과면 `null`, 아니면 화면에 그대로 보여줄 문구. */
  validate: (text: string) => string | null;
  onConfirm: (text: string) => void;
  onClose: () => void;
}) {
  const { visible, onClose, ...sheet } = props;

  return (
    <Modal visible={visible} transparent animationType="fade" onRequestClose={onClose}>
      {/* 🔴 치는 중인 값(초안)은 이 안의 Sheet 가 들고 있다. RN Modal 은 닫혀 있는 동안
          자식을 렌더하지 않으므로, 열 때마다 Sheet 가 새로 마운트되며 `value` 에서 다시
          시작한다. 초안을 바깥으로 올리면 취소하고 다시 열었을 때 지난번에 치다 만
          값이 남는다. */}
      <NumberInputSheet {...sheet} onClose={onClose} />
    </Modal>
  );
}

function NumberInputSheet({
  title,
  hint,
  unit,
  value,
  maxLength,
  decimal = false,
  validate,
  onConfirm,
  onClose,
}: {
  title: string;
  hint?: string;
  unit: string;
  value: string;
  maxLength: number;
  decimal?: boolean;
  validate: (text: string) => string | null;
  onConfirm: (text: string) => void;
  onClose: () => void;
}) {
  const [draft, setDraft] = useState(value);
  const [error, setError] = useState<string | null>(null);

  const insets = useSafeAreaInsets();
  const keyboard = useKeyboardHeight();

  function handleConfirm() {
    const message = validate(draft);
    if (message !== null) {
      setError(message);
      return;
    }

    onConfirm(draft);
    onClose();
  }

  return (
    <Pressable style={styles.backdrop} onPress={onClose}>
      <Pressable
        // 🔴 키보드 높이에 **시스템 바 높이를 더한다**(S15P11E205-276).
        //
        //    예전에는 `keyboard > 0 ? keyboard : insets.bottom` 이었다 — 안드로이드의
        //    키보드 높이가 내비게이션 바를 포함한 값이라고 봤기 때문이다. 실기기
        //    (SM-G973N, `edgeToEdgeEnabled=true`)에서는 **포함하지 않는다.** 그래서
        //    시트가 내비 바 높이만큼 덜 올라가고, 그 높이에 걸쳐 있던 취소·확인 버튼이
        //    키보드에 잘렸다.
        //
        //    엣지 투 엣지에서는 창이 내비 바 뒤까지 그려지므로 IME 인셋과 내비 바 인셋이
        //    **각각 따로** 온다. 둘 다 피해야 버튼이 온전히 보인다.
        style={[
          styles.sheet,
          { paddingBottom: keyboard + insets.bottom + 16 },
        ]}
        onPress={(e) => e.stopPropagation()}
      >
        <Text style={styles.title}>{title}</Text>

        <View style={[styles.inputBox, error !== null && styles.inputBoxError]}>
          <TextInput
            style={styles.input}
            value={draft}
            keyboardType={decimal ? "decimal-pad" : "number-pad"}
            maxLength={maxLength}
            // 시트를 연 목적이 입력이라 바로 칠 수 있게 한다.
            autoFocus
            // 처음 한 글자를 치면 통째로 바뀐다. 소수점 값이라 뒤에서부터 지우는 것보다
            // 새로 치는 쪽이 빠르다.
            selectTextOnFocus
            // 치는 동안에는 빨간 글씨를 지운다 — 고치고 있는데 계속 틀렸다고 하면 시끄럽다.
            onChangeText={(text) => {
              setDraft(text);
              setError(null);
            }}
            // 키보드의 완료 키로도 끝낼 수 있다.
            returnKeyType="done"
            onSubmitEditing={handleConfirm}
          />
          <Text style={styles.unit}>{unit}</Text>
        </View>

        {error !== null ? (
          <Text style={styles.error}>{error}</Text>
        ) : hint ? (
          <Text style={styles.hint}>{hint}</Text>
        ) : null}

        <View style={styles.actions}>
          <Pressable style={[styles.btn, styles.cancelBtn]} onPress={onClose}>
            <Text style={styles.cancelBtnText}>취소</Text>
          </Pressable>

          <Pressable style={[styles.btn, styles.confirmBtn]} onPress={handleConfirm}>
            <Text style={styles.confirmBtnText}>확인</Text>
          </Pressable>
        </View>
      </Pressable>
    </Pressable>
  );
}

/**
 * 지금 떠 있는 키보드의 높이. 없으면 0.
 *
 * 🔴 `KeyboardAvoidingView` 를 쓰지 않는다. 안드로이드에서는 `Modal` 이 별도 창이라
 *    창 크기가 줄지 않고, 그래서 시트가 키보드를 그대로 뒤집어쓴다.
 *
 * 🔴 iOS 는 키보드가 **올라오기 전에** `will` 이벤트를 준다. 시트가 키보드와 같이
 *    올라가서 따라붙는 것처럼 보인다. 안드로이드에는 그 이벤트가 없어(뜬 뒤에 오는
 *    `did` 뿐) 한 박자 뒤에 자리를 잡는데, 두 플랫폼에 같은 이벤트를 쓰면 iOS 도
 *    키보드가 다 뜬 뒤에야 움직여서 시트가 한 번 튄다.
 */
function useKeyboardHeight() {
  const [height, setHeight] = useState(0);

  useEffect(() => {
    const ios = Platform.OS === "ios";

    const show = Keyboard.addListener(
      ios ? "keyboardWillShow" : "keyboardDidShow",
      (e) => setHeight(e.endCoordinates.height),
    );
    const hide = Keyboard.addListener(
      ios ? "keyboardWillHide" : "keyboardDidHide",
      () => setHeight(0),
    );

    return () => {
      show.remove();
      hide.remove();
    };
  }, []);

  return height;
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
    // paddingBottom 은 키보드·시스템 바 높이에 따라 달라서 컴포넌트에서 준다.
  },

  title: {
    fontSize: 16,
    fontFamily: "Pretendard-Bold",
    color: colors.text,
  },

  inputBox: {
    flexDirection: "row",
    alignItems: "center",
    justifyContent: "center",
    gap: 8,
    backgroundColor: colors.inputBg,
    borderWidth: 1,
    borderColor: colors.border,
    borderRadius: 12,
    paddingHorizontal: 16,
    paddingVertical: 14,
    marginTop: 12,
  },

  inputBoxError: {
    borderColor: colors.nh3Danger,
  },

  input: {
    flex: 1,
    fontSize: 24,
    fontFamily: "Pretendard-Bold",
    color: colors.text,
    padding: 0,
    textAlign: "right",
  },

  unit: {
    fontSize: 14,
    fontFamily: "Pretendard-SemiBold",
    color: colors.textMuted,
    // 단위 자리를 고정한다. 없으면 개 와 SG 에서 숫자의 가운데가 서로 다른 데 놓인다.
    minWidth: 28,
  },

  hint: {
    fontSize: 12,
    fontFamily: "Pretendard-Medium",
    color: colors.textMuted,
    marginTop: 8,
  },

  error: {
    fontSize: 12,
    fontFamily: "Pretendard-Bold",
    color: colors.nh3Danger,
    marginTop: 8,
  },

  actions: {
    flexDirection: "row",
    gap: 8,
    marginTop: 16,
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
    fontFamily: "Pretendard-Bold",
    color: colors.textSubtle,
  },

  confirmBtn: {
    backgroundColor: colors.text,
  },

  confirmBtnText: {
    fontSize: 14,
    fontFamily: "Pretendard-Bold",
    color: colors.white,
  },
});
