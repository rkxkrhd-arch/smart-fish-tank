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
import { FeedResultModal } from "@/components/manual-control/feed-result-modal";
import { NumberInputModal } from "@/components/manual-control/number-input-modal";
import { TimePickerModal } from "@/components/manual-control/time-picker-modal";
import { Text } from "@/components/text";
import {
  FEED_AMOUNT_MAX,
  FEED_AMOUNT_MIN,
  INITIAL_FEED_AMOUNT,
  INITIAL_FEED_TIME,
  parseFeedAmount,
} from "@/constants/manual-control";
import { colors } from "@/constants/theme";
import { useFeedNow } from "@/hooks/use-feed-now";
import { FeedingSettingState } from "@/hooks/use-feeding-setting";

type Session = { userId: number; tankId: number };

/**
 * 급여 영역.
 *
 * <h2>급여량이 하나인 이유</h2>
 *
 * "지금 급여" 와 "급여 예약" 이 **같은 급여량 입력칸**을 쓴다. 어항 하나에 사료도 하나고
 * 적정량은 어종·마릿수로 정해지는 값이라, 즉시와 예약이 다를 이유가 없다. 두 칸으로 나누면
 * 사용자는 "지금은 3개인데 예약은 왜 2개지" 를 스스로 관리해야 한다.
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

  /**
   * 지금 급여의 진행 상태 (S15P11E205-271).
   *
   * 🔴 예전에는 `sending` 이라는 불리언 하나였고, `POST` 가 돌아오면 곧바로 풀렸다.
   *    그런데 `POST` 가 돌아온 시점은 **"명령을 보냈다"** 까지다 — 사료가 나왔는지는
   *    몇 초 뒤 기기가 보고해야 안다. 이 훅이 그 보고를 폴링하고, 그동안 `busy` 를
   *    유지해 버튼을 잠근다. 결과가 나오기 전에 다시 눌리면 사료가 두 번 나간다.
   */
  const feedNow = useFeedNow();

  const { setting } = feeding;

  /**
   * 요청이 날아가 있는 동안 저장·급여 버튼을 잠근다. **경합 방지용**이라
   * 훅의 `busy`(종류 무관)를 쓴다 — 훅이 어차피 겹친 요청을 거부하는데,
   * 버튼이 눌리는 채로 두면 "저장하지 못했어요" 알림만 뜬다.
   */
  const locked = session === null || feedNow.busy || feeding.busy;

  /**
   * 이 카드가 **스스로** 저장 중인가.
   *
   * 🔴 흐리게·스피너 같은 시각 표시는 이것만 본다. `busy` 로 하면 자동 제어 카드의
   *    급여 토글을 눌렀을 때 아래 급여 카드가 통째로 잠기고 저장 버튼이 스피너로 바뀐다 —
   *    누르지도 않은 곳이 리로딩되는 것처럼 보인다.
   */
  const savingHere = feedNow.busy || feeding.pending === "save";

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

  // 🔴 **개수로 읽을 수 없는 값은 입력칸에 올리지 않는다**(S15P11E205-276).
  //
  //    이 필드는 그램이던 시절의 값을 그대로 들고 있을 수 있다(`0.2`). 그걸 그대로
  //    보여주면 "0.2 개" 라는 말이 안 되는 표시가 되고, 시트를 열면 안드로이드의 정수
  //    키보드가 소수점을 걸러 `02` 로 뭉개진다.
  //
  //    반올림해서 채우지도 않는다 — 단위가 바뀌었으므로 옛 숫자는 개수로서 **근거가 없다.**
  //    지어낸 값을 채우면 사용자가 정한 적 없는 개수로 급여가 나간다. 화면 기본값을 두고
  //    사용자가 새로 정하게 한다. 저장 전까지 "지금 급여" 는 저장된 값으로 나가고,
  //    그 어긋남은 `handleFeedNow` 가 알린다.
  useEffect(() => {
    if (savedAmountG === null) return;
    if (parseFeedAmount(String(savedAmountG)) === null) return;

    setAmount(String(savedAmountG));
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
        `${FEED_AMOUNT_MIN} ~ ${FEED_AMOUNT_MAX} 사이의 정수로 입력해주세요.`,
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
    const savedCount = setting?.publishable ? setting.amountG : null;
    if (savedCount === null) {
      Alert.alert(
        "급여 설정을 먼저 저장해주세요",
        "기기는 저장된 급여량으로 급여해요. 급여량과 예약 시각을 저장한 뒤에 다시 눌러주세요.",
      );
      return;
    }

    // 저장하지 않은 초안이 남아 있으면 알려준다. 안 알리면 "3개를 급여할까요" 로 묻고
    // 실제로는 1개가 나가는, 화면이 거짓말하는 상태가 된다.
    const draftCount = parseFeedAmount(amount);
    const unsaved = draftCount !== null && draftCount !== savedCount;

    Alert.alert(
      "수동 급여",
      `${savedCount}개를 지금 급여할까요?` +
        (unsaved
          ? `\n\n입력칸의 ${draftCount}개는 아직 저장되지 않았어요. 그 양으로 급여하려면 먼저 저장해주세요.`
          : ""),
      [
        { text: "취소", style: "cancel" },
        // 여기서부터는 훅이 맡는다 — 명령을 보내고, 기기 보고를 폴링하고,
        // 그 상태를 아래 `FeedResultModal` 이 그린다.
        { text: "급여", onPress: () => feedNow.start(session) },
      ],
    );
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
      `매일 ${saved.feedTime} 에 ${saved.amountG}개를 급여합니다.` +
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
            <Text style={styles.amountUnit}>개</Text>
            <Ionicons name="chevron-forward" size={14} color={colors.textMuted} />
          </TouchableOpacity>
        </ControlRow>

        <NumberInputModal
          visible={showAmountInput}
          title="급여량"
          hint={`사료 개수를 ${FEED_AMOUNT_MIN} ~ ${FEED_AMOUNT_MAX} 사이의 정수로 입력해주세요.`}
          unit="개"
          value={amount}
          // 개수는 네 자리까지다(FEED_AMOUNT_MAX). 소수점이 없으므로 자리수가 곧 길이다.
          maxLength={4}
          validate={(text) =>
            parseFeedAmount(text) === null
              ? `${FEED_AMOUNT_MIN} ~ ${FEED_AMOUNT_MAX} 사이의 정수로 입력해주세요.`
              : null
          }
          onConfirm={setAmount}
          onClose={() => setShowAmountInput(false)}
        />

        <View style={styles.divider} />

        <ControlRow icon="time-outline" label="급여 예약">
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

        {/* 🔴 저장은 **두 줄 아래**에 온다. 예전에는 급여 예약 줄 오른쪽에 붙어 있었는데,
            그 자리에서는 시각만 저장하는 버튼으로 읽힌다 — 실제로는 급여량까지 함께
            보내는 전체 교체다(`handleSaveSchedule`). 두 입력 아래에 가로로 깔면
            "위의 두 값을 저장한다" 가 배치만으로 보인다. */}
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

        <View style={styles.divider} />

        <TouchableOpacity
          style={[styles.feedNowBtn, savingHere && styles.btnLocked]}
          activeOpacity={0.7}
          disabled={locked}
          onPress={handleFeedNow}
        >
          {feedNow.busy ? (
            <ActivityIndicator size="small" color={colors.white} />
          ) : (
            <Text style={styles.feedNowBtnText}>수동 급여</Text>
          )}
        </TouchableOpacity>
      </View>

      {/* 명령을 보내는 중 → 급여 중 → 성공·실패까지를 한 화면이 이어서 보여준다.
          🔴 수동 급여는 푸시가 오지 않으므로(백엔드가 일부러 끈다) 여기서 놓치면
             결과를 다시 볼 곳이 알림함뿐이다. */}
      <FeedResultModal
        phase={feedNow.phase}
        title={feedNow.title}
        message={feedNow.message}
        onClose={feedNow.dismiss}
      />

      <Text style={styles.note}>수동 급여와 예약 급여는 같은 값을 씁니다.</Text>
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

/*
 * 🔴 `describeFeedResult` 가 여기 있었다. `useFeedNow` 로 옮겼다(S15P11E205-271).
 *
 * 문구가 **명령 응답(`FeedNowResult`)만으로 정해지지 않기** 때문이다. 이제는 기기가
 * 보고한 실행 결과까지 봐야 하고, 그 둘은 시점이 다르다(즉시 / 몇 초 뒤). 화면 파일에
 * 두면 "지금 어느 단계의 문구인가" 를 컴포넌트가 관리해야 한다.
 *
 * 여기 다시 만들지 마라 — 두 곳에서 문구를 만들면 같은 실패가 화면마다 다르게 읽힌다.
 */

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
    fontFamily: "Pretendard-Bold",
    color: colors.text,
    minWidth: 48,
    textAlign: "right",
  },

  amountUnit: {
    fontSize: 12,
    color: colors.textMuted,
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
    fontFamily: "Pretendard-Bold",
    color: colors.text,
  },

  // 저장·수동 급여는 **같은 모양이다.** 둘 다 카드 폭을 채우는 동작 버튼이고,
  // 색을 다르게 두면 한쪽이 덜 중요한 버튼으로 읽힌다(2026-08-06 결정).
  saveBtn: {
    backgroundColor: colors.text,
    borderRadius: 12,
    alignItems: "center",
    justifyContent: "center",
    paddingVertical: 14,
    marginVertical: 14,
    // 저장 중 스피너로 바뀌어도 버튼 높이가 흔들리지 않게 고정한다.
    minHeight: 48,
  },

  saveBtnText: {
    fontSize: 14,
    fontFamily: "Pretendard-Bold",
    color: colors.white,
  },

  feedNowBtn: {
    backgroundColor: colors.text,
    borderRadius: 12,
    alignItems: "center",
    justifyContent: "center",
    paddingVertical: 14,
    marginVertical: 14,
    minHeight: 48,
  },

  feedNowBtnText: {
    fontSize: 14,
    fontFamily: "Pretendard-Bold",
    color: colors.white,
  },

  btnLocked: {
    opacity: 0.5,
  },
});
