import { Ionicons } from "@expo/vector-icons";
import { ActivityIndicator, Modal, Pressable, StyleSheet, View } from "react-native";

import { Text } from "@/components/text";
import { colors } from "@/constants/theme";
import { FeedPhase } from "@/hooks/use-feed-now";

/**
 * 급여 진행·결과 모달 (S15P11E205-271).
 *
 * <h2>왜 `Alert.alert` 가 아닌가</h2>
 *
 * 예전에는 급여 버튼을 누르면 "급여를 시작했어요" 라는 `Alert` 하나만 떴다. **거기서
 * 끝이었다** — 사료가 실제로 나왔는지는 몇 초 뒤 도착하는 기기 보고를 받아야 아는데,
 * 그 시점에는 이미 알림이 닫혀 있었다. 그래서 사용자는 급여기 소리를 듣거나 어항을
 * 들여다보는 수밖에 없었다.
 *
 * `Alert` 는 **한 번 뜨고 끝나는** 물건이라 "기다리는 중 → 결과" 로 바뀔 수가 없다.
 * 그래서 상태를 들고 있을 수 있는 모달로 바꿨다.
 *
 * <h2>🔴 결과가 나오기 전에는 닫는 버튼이 하나뿐이다</h2>
 *
 * 진행 중에는 배경을 눌러도 닫히지 않는다. 실수로 닫으면 결과를 다시 볼 방법이 없어서
 * (수동 급여는 푸시를 보내지 않는다 — `FeederInboundService`) 사용자가 다시 누르게 되고,
 * 그때 **사료가 두 번 나간다.** 닫으려면 "닫기" 를 명시적으로 눌러야 한다.
 */
export function FeedResultModal({
  phase,
  title,
  message,
  onClose,
}: {
  phase: FeedPhase;
  title: string;
  message: string;
  onClose: () => void;
}) {
  const running = phase === "sending" || phase === "waiting";

  return (
    <Modal
      visible={phase !== "idle"}
      transparent
      animationType="fade"
      // 안드로이드 뒤로가기. 진행 중에도 막지 않는다 — 시스템 제스처를 가로채면
      // 앱이 멈춘 것처럼 느껴진다. 폴링은 dismiss 가 정리한다.
      onRequestClose={onClose}
    >
      {/* 진행 중에는 배경 탭으로 닫히지 않는다(위 주석). Pressable 을 조건부로
          비활성화한다 — 아예 View 로 바꾸면 결과 화면에서 배경 탭이 사라진다. */}
      <Pressable
        style={styles.backdrop}
        disabled={running}
        onPress={running ? undefined : onClose}
      >
        {/* 시트 안쪽 탭이 배경까지 올라가지 않게 막는다. */}
        <Pressable style={styles.sheet} onPress={() => {}}>
          <PhaseIcon phase={phase} />

          <Text style={styles.title}>{title}</Text>
          {message !== "" && <Text style={styles.message}>{message}</Text>}

          <Pressable
            style={[styles.btn, running ? styles.btnQuiet : styles.btnStrong]}
            onPress={onClose}
          >
            <Text style={running ? styles.btnQuietText : styles.btnStrongText}>
              {/* 진행 중에 "확인" 이라고 쓰면 결과를 확인했다는 뜻으로 읽힌다.
                  아직 아무것도 확인되지 않았다. */}
              {running ? "닫기" : "확인"}
            </Text>
          </Pressable>
        </Pressable>
      </Pressable>
    </Modal>
  );
}

/**
 * 상태를 한눈에 보여주는 아이콘.
 *
 * 🔴 `timeout` 에 실패 아이콘(빨강 X)을 쓰지 않는다. 타임아웃은 **급여가 됐는지 우리가
 *    모른다**는 뜻이지 실패했다는 뜻이 아니다. 빨간 X 를 보면 사용자는 다시 누르고,
 *    급여가 실제로는 성공했었다면 사료가 두 번 나간다. 그래서 물음표에 노란색이다.
 */
function PhaseIcon({ phase }: { phase: FeedPhase }) {
  if (phase === "sending" || phase === "waiting") {
    return (
      <View style={[styles.iconCircle, { backgroundColor: colors.offTint }]}>
        <ActivityIndicator size="small" color={colors.textMuted} />
      </View>
    );
  }

  const [name, tint, color] =
    phase === "success"
      ? (["checkmark", colors.onTint, colors.onIcon] as const)
      : phase === "timeout"
        ? (["help", "#fef3c7", colors.nh3Caution] as const)
        : (["close", "#fee2e2", colors.nh3Danger] as const);

  return (
    <View style={[styles.iconCircle, { backgroundColor: tint }]}>
      <Ionicons name={name} size={26} color={color} />
    </View>
  );
}

const styles = StyleSheet.create({
  backdrop: {
    flex: 1,
    backgroundColor: "rgba(0, 0, 0, 0.45)",
    justifyContent: "center",
    // 시트가 가운데 뜬다. 급여량 입력 시트와 달리 키보드가 없어서 아래에 붙일 이유가
    // 없고, 결과는 화면 한가운데서 읽는 편이 눈에 잘 들어온다.
    paddingHorizontal: 32,
  },

  sheet: {
    backgroundColor: colors.bg,
    borderRadius: 20,
    paddingHorizontal: 20,
    paddingTop: 24,
    paddingBottom: 16,
    alignItems: "center",
  },

  iconCircle: {
    width: 52,
    height: 52,
    borderRadius: 26,
    alignItems: "center",
    justifyContent: "center",
    marginBottom: 14,
  },

  title: {
    fontSize: 16,
    fontFamily: "Pretendard-Bold",
    color: colors.text,
    textAlign: "center",
  },

  message: {
    fontSize: 13,
    fontFamily: "Pretendard-Medium",
    color: colors.textSubtle,
    textAlign: "center",
    lineHeight: 19,
    marginTop: 8,
  },

  btn: {
    alignSelf: "stretch",
    borderRadius: 12,
    alignItems: "center",
    justifyContent: "center",
    paddingVertical: 13,
    minHeight: 46,
    marginTop: 20,
  },

  btnStrong: {
    backgroundColor: colors.text,
  },

  btnStrongText: {
    fontSize: 14,
    fontFamily: "Pretendard-SemiBold",
    color: colors.white,
  },

  btnQuiet: {
    borderWidth: 1,
    borderColor: colors.border,
  },

  btnQuietText: {
    fontSize: 14,
    fontFamily: "Pretendard-SemiBold",
    color: colors.textSubtle,
  },
});
