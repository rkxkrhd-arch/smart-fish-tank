import { Ionicons } from "@expo/vector-icons";
import { useEffect, useState } from "react";
import {
  ActivityIndicator,
  Alert,
  StyleSheet,
  TouchableOpacity,
  View,
} from "react-native";

import { ControlRow } from "@/components/manual-control/control-row";
import { NumberInputModal } from "@/components/manual-control/number-input-modal";
import { TimePickerModal } from "@/components/manual-control/time-picker-modal";
import { Text } from "@/components/text";
import {
  FEED_AMOUNT_MAX_G,
  FEED_AMOUNT_MIN_G,
  INITIAL_FEED_AMOUNT,
  INITIAL_FEED_TIME,
  parseFeedAmount,
} from "@/constants/manual-control";
import { colors } from "@/constants/theme";
import { FeedingSettingState } from "@/hooks/use-feeding-setting";
import { FeedNowResult, feedNow } from "@/lib/api/feed";

type Session = { userId: number; tankId: number };

/**
 * 급여 영역.
 *
 * <h2>급여량이 하나인 이유</h2>
 *
 * "지금 급여" 와 "급여 예약" 이 **같은 급여량 입력칸**을 쓴다. 어항 하나에 사료도 하나고
 * 적정량은 어종·마릿수로 정해지는 값이라, 즉시와 예약이 다를 이유가 없다. 두 칸으로 나누면
 * 사용자는 "지금은 0.5g 인데 예약은 왜 0.3g 이지" 를 스스로 관리해야 한다.
 *
 * <h2>설정은 훅이 소유한다</h2>
 *
 * 저장된 값은 {@link FeedingSettingState}(`useFeedingSetting`)가 들고 있고 이 컴포넌트는
 * **입력 중인 값(초안)** 만 들고 있다. 자동 제어 카드의 "급여 자동제어" 토글이 같은 설정을
 * 보기 때문이다 — 각자 불러오면 한쪽에서 저장한 값이 다른 쪽에 반영되지 않는다.
 */
export function FeedSection({
  session,
  feeding,
}: {
  session: Session | null;
  feeding: FeedingSettingState;
}) {
  const [amount, setAmount] = useState(INITIAL_FEED_AMOUNT);
  const [feedTime, setFeedTime] = useState(INITIAL_FEED_TIME);
  const [showTimePicker, setShowTimePicker] = useState(false);
  const [showAmountInput, setShowAmountInput] = useState(false);

  /** 급여 명령이 날아가 있는 동안 버튼을 잠근다. 연타로 사료가 두 번 나가는 걸 막는다. */
  const [sending, setSending] = useState(false);

  const { setting } = feeding;

  /**
   * 요청이 날아가 있는 동안 저장·급여 버튼을 잠근다. **경합 방지용**이라
   * 훅의 `busy`(종류 무관)를 쓴다 — 훅이 어차피 겹친 요청을 거부하는데,
   * 버튼이 눌리는 채로 두면 "저장하지 못했어요" 알림만 뜬다.
   */
  const locked = session === null || sending || feeding.busy;

  /**
   * 이 카드가 **스스로** 저장 중인가.
   *
   * 🔴 흐리게·스피너 같은 시각 표시는 이것만 본다. `busy` 로 하면 자동 제어 카드의
   *    급여 토글을 눌렀을 때 아래 급여 카드가 통째로 잠기고 저장 버튼이 스피너로 바뀐다 —
   *    누르지도 않은 곳이 리로딩되는 것처럼 보인다.
   */
  const savingHere = sending || feeding.pending === "save";

  // 저장된 설정을 입력칸에 반영한다.
  //
  // 🔴 의존성이 `setting` 객체가 아니라 **값**이다. 객체로 두면 자동 급여 토글처럼
  //    `active` 만 바뀌는 갱신에도 이 효과가 다시 돌아 **입력 중이던 값이 서버 값으로
  //    되돌아간다.** 급여량을 고치다 토글을 건드리면 타이핑이 날아가는 상태였다.
  //
  // 🔴 null 인 필드는 건드리지 않는다 — 서버가 "설정한 적 없음" 을 null 로 준다.
  //    그걸 화면 기본값으로 덮어쓰면 사용자가 정한 값과 구분이 사라진다.
  const savedAmountG = setting?.amountG ?? null;
  const savedFeedTime = setting?.feedTime ?? null;

  useEffect(() => {
    if (savedAmountG !== null) setAmount(String(savedAmountG));
  }, [savedAmountG]);

  useEffect(() => {
    if (savedFeedTime !== null) setFeedTime(parseFeedTime(savedFeedTime));
  }, [savedFeedTime]);

  /**
   * 급여량을 읽고 검사한다. 잘못된 값이면 안내하고 null 을 준다.
   *
   * 값이 시트를 거쳐 들어오면서(`NumberInputModal` 의 `validate`) 여기까지 잘못된 값이
   * 올라오는 길은 사실상 없다. 그래도 남겨둔다 — 서버로 나가기 직전의 마지막 관문이고,
   * 나중에 값을 넣는 길이 하나 더 생겼을 때 조용히 통과하면 안 된다.
   */
  function readAmount(): number | null {
    const value = parseFeedAmount(amount);
    if (value === null) {
      Alert.alert(
        "급여량을 확인해주세요",
        `${FEED_AMOUNT_MIN_G} ~ ${FEED_AMOUNT_MAX_G} 사이의 숫자로, 소수점 두 자리까지 입력해주세요.`,
      );
      return null;
    }
    return value;
  }

  /**
   * 지금 급여한다.
   *
   * 🔴 **입력칸 값이 아니라 저장된 급여량으로 나간다**(S15P11E205-257). 명령 페이로드에
   *    급여량이 실리지 않고, 기기가 `config/feeder/schedules` 로 받아 둔 값을 쓰기 때문이다.
   *    그래서 입력칸을 고쳐 놓고 저장하지 않은 채 누르면 **화면과 실제가 어긋난다** —
   *    그 어긋남을 확인 문구에 그대로 적는다.
   */
  function handleFeedNow() {
    if (session === null || locked) return;

    // publishable=false 는 기기에 급여량이 없다는 뜻이다. 서버도 거절하므로 미리 막는다.
    const savedG = setting?.publishable ? setting.amountG : null;
    if (savedG === null) {
      Alert.alert(
        "급여 설정을 먼저 저장해주세요",
        "기기는 저장된 급여량으로 급여해요. 급여량과 예약 시각을 저장한 뒤에 다시 눌러주세요.",
      );
      return;
    }

    // 저장하지 않은 초안이 남아 있으면 알려준다. 안 알리면 "3g 을 급여할까요" 로 묻고
    // 실제로는 0.5g 이 나가는, 화면이 거짓말하는 상태가 된다.
    const draftG = parseFeedAmount(amount);
    const unsaved = draftG !== null && draftG !== savedG;

    Alert.alert(
      "지금 급여",
      `${savedG}g 을 지금 급여할까요?` +
        (unsaved
          ? `\n\n입력칸의 ${draftG}g 은 아직 저장되지 않았어요. 그 양으로 급여하려면 먼저 저장해주세요.`
          : ""),
      [
        { text: "취소", style: "cancel" },
        { text: "급여", onPress: () => runFeedNow(session) },
      ],
    );
  }

  async function runFeedNow(current: Session) {
    setSending(true);
    const result = await feedNow(current.userId, current.tankId);
    setSending(false);

    if (result === null) {
      Alert.alert(
        "급여 요청을 보내지 못했어요",
        "네트워크 상태를 확인하고 다시 시도해주세요.",
      );
      return;
    }

    const [title, message] = describeFeedResult(result);
    Alert.alert(title, message);
  }

  async function handleSaveSchedule() {
    if (session === null || locked) return;

    // 설정을 못 받아온 상태다. PUT 이 전체 교체라 그냥 저장하면 서버에 있던
    // 시각·급여량을 화면 기본값으로 덮어쓴다.
    if (feeding.loadFailed) {
      Alert.alert(
        "설정을 불러오지 못했어요",
        "지금 저장하면 서버에 저장된 값을 덮어쓸 수 있어요. 화면을 닫았다 다시 열어주세요.",
      );
      return;
    }

    const amountG = readAmount();
    if (amountG === null) return;

    const saved = await feeding.save({ feedTime: formatTime(feedTime), amountG });

    if (saved === null) {
      Alert.alert(
        "저장하지 못했어요",
        "네트워크 상태를 확인하고 다시 시도해주세요.",
      );
      return;
    }

    // 입력칸은 위의 useEffect 가 저장된 값으로 맞춘다.
    Alert.alert(
      "급여 설정을 저장했어요",
      `매일 ${saved.feedTime} 에 ${saved.amountG}g 을 급여합니다.` +
        // 저장만으로는 자동 급여가 켜지지 않는다(active 는 토글이 소유한다).
        // 여기서 알려주지 않으면 저장했는데 왜 안 나가느냐가 된다.
        (saved.active
          ? ""
          : "\n\n자동 급여는 꺼져 있어요. 자동 제어의 급여 자동제어를 켜주세요."),
    );
  }

  return (
    <>
      <View style={styles.card}>
        <ControlRow icon="nutrition-outline" label="급여량">
          {/* 값은 시트에서 친다. 카드 안에서 바로 치면 키보드가 이 줄을 덮는다
              (`NumberInputModal` 주석). 자기 저장 중에만 막는다 — 토글 요청 때문에
              입력칸이 잠기면 이유를 알 수 없다. */}
          <TouchableOpacity
            style={styles.amountBox}
            activeOpacity={0.7}
            disabled={savingHere}
            onPress={() => setShowAmountInput(true)}
          >
            <Text style={styles.amountValue}>{amount}</Text>
            <Text style={styles.amountUnit}>g</Text>
            <Ionicons name="chevron-forward" size={14} color={colors.textMuted} />
          </TouchableOpacity>
        </ControlRow>

        <NumberInputModal
          visible={showAmountInput}
          title="급여량"
          hint={`${FEED_AMOUNT_MIN_G} ~ ${FEED_AMOUNT_MAX_G} 사이, 소수점 두 자리까지`}
          unit="g"
          value={amount}
          maxLength={7}
          validate={(text) =>
            parseFeedAmount(text) === null
              ? `${FEED_AMOUNT_MIN_G} ~ ${FEED_AMOUNT_MAX_G} 사이의 숫자로, 소수점 두 자리까지 입력해주세요.`
              : null
          }
          onConfirm={setAmount}
          onClose={() => setShowAmountInput(false)}
        />

        <View style={styles.divider} />

        <ControlRow icon="time-outline" label="급여 예약">
          <View style={styles.valueRow}>
            <TouchableOpacity
              style={styles.timeBtn}
              activeOpacity={0.7}
              disabled={savingHere}
              onPress={() => setShowTimePicker(true)}
            >
              <Text style={styles.timeBtnText}>{formatTime(feedTime)}</Text>
              {/* 눌러서 고르는 곳이라는 표시. 없으면 그냥 적혀 있는 시각으로 보인다. */}
              <Ionicons name="chevron-down" size={14} color={colors.textMuted} />
            </TouchableOpacity>

            <TouchableOpacity
              style={[styles.saveBtn, savingHere && styles.btnLocked]}
              activeOpacity={0.7}
              disabled={locked}
              onPress={handleSaveSchedule}
            >
              {feeding.pending === "save" ? (
                <ActivityIndicator size="small" color={colors.white} />
              ) : (
                <Text style={styles.saveBtnText}>저장</Text>
              )}
            </TouchableOpacity>
          </View>
        </ControlRow>

        {/* 고른 시각은 아직 초안이다 — 저장 버튼을 눌러야 서버로 간다.
            여기서 바로 저장하지 않는 이유는 급여량이 같은 카드에 있어서다.
            시각만 먼저 저장되면 화면의 급여량과 기기의 급여량이 어긋난다. */}
        <TimePickerModal
          visible={showTimePicker}
          value={feedTime}
          onConfirm={setFeedTime}
          onClose={() => setShowTimePicker(false)}
        />

        <View style={styles.divider} />

        <TouchableOpacity
          style={[styles.feedNowBtn, savingHere && styles.btnLocked]}
          activeOpacity={0.7}
          disabled={locked}
          onPress={handleFeedNow}
        >
          {sending ? (
            <ActivityIndicator size="small" color={colors.onBorder} />
          ) : (
            <Text style={styles.feedNowBtnText}>지금 급여</Text>
          )}
        </TouchableOpacity>
      </View>

      <Text style={styles.note}>
        급여량은 저장해야 기기에 반영돼요. 지금 급여와 예약이 같은 값을 씁니다.
      </Text>
    </>
  );
}

/** "HH:mm" → Date. 날짜는 의미가 없다(매일 반복되는 벽시계 시각). */
function parseFeedTime(text: string): Date {
  const [h, m] = text.split(":").map(Number);
  if (!Number.isInteger(h) || !Number.isInteger(m)) return INITIAL_FEED_TIME;
  return new Date(2000, 0, 1, h, m);
}

function formatTime(date: Date) {
  const h = String(date.getHours()).padStart(2, "0");
  const m = String(date.getMinutes()).padStart(2, "0");
  return `${h}:${m}`;
}

/**
 * 급여 응답을 사용자 문구로 옮긴다.
 *
 * ⚠️ **"급여 완료" 라고 쓰지 않는다.** 서버가 아는 것은 "명령을 보냈는가" 까지이고
 * 사료가 실제로 나왔는지는 급여기의 결과 보고를 받아야 안다
 * (백엔드 `FeedResponse` 주석 — "dispatchStatus 는 보냈는가이지 나왔는가가 아니다").
 */
function describeFeedResult(result: FeedNowResult): [string, string] {
  // 명령을 아예 만들지 못한 경우다. 서버가 이유를 문장으로 주므로 그대로 보여준다.
  if (result.rejectReason) {
    return ["급여하지 못했어요", result.rejectReason];
  }

  switch (result.dispatchStatus) {
    case "SENT":
      // 🔴 화면 입력값으로 폴백하지 않는다(S15P11E205-257). 나가는 양은 서버가 아는
      //    저장값이고, 입력칸의 초안이 아니다. 폴백을 두면 저장하지 않은 값을
      //    "이만큼 급여합니다" 로 보여주게 된다.
      return [
        "급여를 시작했어요",
        result.amountG === null
          ? "저장된 급여량으로 급여합니다."
          : `${result.amountG}g 을 급여합니다.`,
      ];
    case "FAILED":
      return [
        "급여기에 연결할 수 없어요",
        "장치 전원과 네트워크를 확인한 뒤 다시 시도해주세요.",
      ];
    case "PENDING":
    default:
      return [
        "급여 결과를 확인하는 중이에요",
        "명령이 전달됐는지 확인하고 있어요. 잠시 뒤 다시 눌러주세요.",
      ];
  }
}

const styles = StyleSheet.create({
  card: {
    backgroundColor: colors.bg,
    borderRadius: 16,
    borderWidth: 1,
    borderColor: colors.border,
    paddingHorizontal: 14,
    marginBottom: 12,
  },

  divider: {
    height: 1,
    backgroundColor: colors.border,
  },

  // 카드에 붙어 보이도록 위쪽 여백(card 의 marginBottom 12)을 끌어올린다.
  note: {
    fontSize: 11,
    fontFamily: "Pretendard-Medium",
    color: colors.textMuted,
    marginTop: -6,
    marginBottom: 14,
    paddingHorizontal: 4,
  },

  amountBox: {
    flexDirection: "row",
    alignItems: "center",
    gap: 6,
    borderWidth: 1,
    borderColor: colors.border,
    borderRadius: 10,
    paddingHorizontal: 12,
    paddingVertical: 8,
  },

  amountValue: {
    fontSize: 14,
    fontFamily: "Pretendard-SemiBold",
    color: colors.text,
    minWidth: 48,
    textAlign: "right",
  },

  amountUnit: {
    fontSize: 12,
    color: colors.textMuted,
  },

  valueRow: {
    flexDirection: "row",
    alignItems: "center",
    gap: 8,
  },

  timeBtn: {
    flexDirection: "row",
    alignItems: "center",
    gap: 6,
    borderWidth: 1,
    borderColor: colors.border,
    borderRadius: 10,
    paddingHorizontal: 14,
    paddingVertical: 8,
  },

  timeBtnText: {
    fontSize: 14,
    fontFamily: "Pretendard-SemiBold",
    color: colors.text,
  },

  saveBtn: {
    backgroundColor: colors.text,
    borderRadius: 10,
    paddingHorizontal: 14,
    paddingVertical: 9,
    // 저장 중 스피너로 바뀌어도 버튼 크기가 흔들리지 않게 고정한다.
    minWidth: 58,
    minHeight: 34,
    alignItems: "center",
    justifyContent: "center",
  },

  saveBtnText: {
    fontSize: 13,
    fontFamily: "Pretendard-SemiBold",
    color: colors.white,
  },

  feedNowBtn: {
    backgroundColor: colors.onTint,
    borderRadius: 12,
    alignItems: "center",
    justifyContent: "center",
    paddingVertical: 14,
    marginVertical: 14,
    minHeight: 48,
  },

  feedNowBtnText: {
    fontSize: 14,
    fontFamily: "Pretendard-SemiBold",
    color: colors.onBorder,
  },

  btnLocked: {
    opacity: 0.5,
  },
});
