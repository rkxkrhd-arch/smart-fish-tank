import { useEffect, useMemo, useState } from "react";
import { Ionicons } from "@expo/vector-icons";
import { useLocalSearchParams, useRouter } from "expo-router";
import {
  ActivityIndicator,
  ScrollView,
  StyleSheet,
  TouchableOpacity,
  View,
} from "react-native";
import { useSafeAreaInsets } from "react-native-safe-area-context";

import { Text } from "@/components/text";
import { colors } from "@/constants/theme";
import { CohabitResultCard } from "@/components/cohabit/result-card";
import { ExplanationState } from "@/components/cohabit/ai-explanation";
import {
  CohabitationResult,
  getCohabitation,
  getCohabitationAi,
} from "@/lib/api/cohabitation";
import { getSpeciesList } from "@/lib/api/species";
import { getMyTankId, getUserId } from "@/lib/storage";

/**
 * 합사 판정 결과 화면.
 *
 * 🔴 결과를 선택 화면 아래에 붙이지 않고 페이지를 나눈 이유
 *
 * 후보가 여러 종이면 카드도 여러 장이라, 한 화면에 이어 붙이면 사용자가 스크롤해서
 * 자기가 방금 고른 목록을 지나쳐야 결과에 닿는다. 그리고 후보를 하나만 바꿔도
 * 결과가 통째로 사라지는데, 화면이 같으면 그 순간이 "눌렀는데 아무 일도 안 일어났다"
 * 로 보인다.
 *
 * <h2>결과를 파라미터로 넘기지 않는다</h2>
 *
 * 넘기는 것은 **무엇을 물었는가**(종 번호·마릿수)뿐이고, 답은 이 화면이 서버에서 받는다.
 * 판정 결과를 JSON 으로 직렬화해 라우터에 실으면 뒤로 갔다 다시 들어올 때 낡은 결과가
 * 그대로 살아난다.
 *
 * <h2>🔴 종마다 따로 부른다</h2>
 *
 * 서버 계약이 한 번에 한 종이고(`?speciesId=&quantity=`), 그 편이 화면에도 맞다 —
 * 한 종이 실패해도 나머지는 보여줄 수 있고, 먼저 온 카드부터 채워진다.
 * **병렬로 부른다.** 순차로 돌리면 후보 5종이 그냥 5배 느리다.
 */
export default function CohabitResultScreen() {
  const router = useRouter();
  const insets = useSafeAreaInsets();
  const { items: itemsParam } = useLocalSearchParams<{ items: string }>();

  const picks = useMemo(() => parsePicks(itemsParam), [itemsParam]);

  // 카드 제목에 쓸 어종 이름. 판정 응답에는 후보 이름이 없다 — 서버는 "무엇을 물었는지"
  // 를 되돌려주지 않고 답만 준다. speciesId 는 환경마다 달라 앱에 박을 수 없어서
  // (lib/api/species.ts) 도감을 받아 번호→이름으로 푼다.
  const [names, setNames] = useState<Map<number, string> | null>(null);
  const [namesFailed, setNamesFailed] = useState(false);

  const [judgments, setJudgments] = useState<Record<number, Judgment>>({});
  const [explanations, setExplanations] = useState<
    Record<number, ExplanationState>
  >({});

  useEffect(() => {
    let cancelled = false;

    (async () => {
      const res = await getSpeciesList();
      if (cancelled) return;

      if (!res.ok) {
        setNamesFailed(true);
        return;
      }
      setNames(new Map(res.species.map((s) => [s.speciesId, s.commonName])));
    })();

    return () => {
      cancelled = true;
    };
  }, []);

  useEffect(() => {
    let cancelled = false;

    (async () => {
      const [userId, tankId] = await Promise.all([getUserId(), getMyTankId()]);
      if (cancelled) return;

      // 온보딩을 마쳤으면 둘 다 있다. 없으면 판정할 어항 자체가 없는 것이다.
      if (userId === null || tankId === null) {
        setJudgments(
          Object.fromEntries(picks.map((p) => [p.speciesId, FAILED])),
        );
        setExplanations(
          Object.fromEntries(picks.map((p) => [p.speciesId, FAILED_TEXT])),
        );
        return;
      }

      // 🔴 판정과 해설을 한꺼번에 병렬로 보낸다. 후보 N종이면 요청이 2N개다.
      //
      //    해설을 판정 뒤에 부르면 화면이 "판정 대기 → 해설 대기" 로 두 번 기다린다.
      //    서버의 해설 엔드포인트는 규칙 판정을 자기가 다시 하므로 판정 결과를
      //    기다릴 이유가 없다 — 그렇게 만든 이유가 CohabitAiService javadoc 에 있다.
      //
      //    각 응답이 오는 대로 그 칸만 채운다. 전부 모아 한 번에 그리면 제일 느린
      //    하나가 나머지를 붙잡고, 판정을 먼저 보여준다는 설계가 무의미해진다.
      await Promise.all([
        ...picks.map(async (pick) => {
          const result = await getCohabitation(
            userId,
            tankId,
            pick.speciesId,
            pick.count,
          );
          if (cancelled) return;

          setJudgments((prev) => ({
            ...prev,
            [pick.speciesId]: result ? { state: "ok", result } : FAILED,
          }));
        }),

        ...picks.map(async (pick) => {
          const ai = await getCohabitationAi(
            userId,
            tankId,
            pick.speciesId,
            pick.count,
          );
          if (cancelled) return;

          setExplanations((prev) => ({
            ...prev,
            [pick.speciesId]: ai
              ? { state: "ok", text: ai.explanation }
              : FAILED_TEXT,
          }));
        }),
      ]);
    })();

    return () => {
      cancelled = true;
    };
  }, [picks]);

  return (
    <ScrollView
      style={{ backgroundColor: colors.bg }}
      contentContainerStyle={[styles.screen, { paddingTop: insets.top + 16 }]}
    >
      <View style={styles.header}>
        <TouchableOpacity
          style={styles.backBtn}
          activeOpacity={0.7}
          onPress={() => router.back()}
        >
          <Ionicons name="arrow-back" size={20} color={colors.iconDark} />
        </TouchableOpacity>
        <Text style={styles.title}>합사 판정 결과</Text>
      </View>

      {picks.length === 0 && (
        <View style={styles.state}>
          <Text style={styles.stateText}>
            판정할 후보가 없어요. 이전 화면에서 어종을 선택해 주세요.
          </Text>
        </View>
      )}

      {namesFailed && picks.length > 0 && (
        <View style={styles.state}>
          <Text style={styles.stateText}>
            어종 정보를 불러오지 못했어요. 잠시 뒤 다시 시도해 주세요.
          </Text>
        </View>
      )}

      {!namesFailed &&
        picks.map((pick) => {
          // 이름과 판정이 따로 도착한다. 둘 중 하나라도 없으면 아직 그릴 수 없다 —
          // 이름 없이 그리면 "3마리" 만 적힌 카드가 나온다.
          const name = names?.get(pick.speciesId);
          const judgment = judgments[pick.speciesId];

          if (!name || !judgment) {
            return (
              <PendingCard
                key={pick.speciesId}
                label={name ? `${name} ${pick.count}마리` : null}
              />
            );
          }

          if (judgment.state === "failed") {
            return (
              <FailedCard
                key={pick.speciesId}
                label={`${name} ${pick.count}마리`}
              />
            );
          }

          return (
            <CohabitResultCard
              key={pick.speciesId}
              speciesName={name}
              count={pick.count}
              result={judgment.result}
              // 키가 아직 없으면 요청이 돌고 있다는 뜻이다. 판정보다 늦게 오는 것이 정상이다.
              explanation={explanations[pick.speciesId] ?? LOADING_TEXT}
            />
          );
        })}
    </ScrollView>
  );
}

/** 아직 답을 기다리는 후보 한 장. 자리를 미리 잡아 카드가 아래에서 튀어 오르지 않게 한다. */
function PendingCard({ label }: { label: string | null }) {
  return (
    <View style={[styles.card, styles.cardCentered]}>
      {label && <Text style={styles.cardLabel}>{label}</Text>}
      <ActivityIndicator color={colors.textMuted} />
      <Text style={styles.stateText}>합사 적합도를 확인하고 있어요...</Text>
    </View>
  );
}

/**
 * 이 후보만 못 받았다. **다른 카드는 그대로 둔다** — 하나가 실패했다고 화면 전체를
 * 오류로 덮으면 이미 받은 판정까지 버리는 것이다.
 */
function FailedCard({ label }: { label: string }) {
  return (
    <View style={[styles.card, styles.cardCentered]}>
      <Text style={styles.cardLabel}>{label}</Text>
      <Ionicons name="cloud-offline-outline" size={20} color={colors.textMuted} />
      <Text style={styles.stateText}>
        이 어종의 판정을 받지 못했어요. 잠시 뒤 다시 시도해 주세요.
      </Text>
    </View>
  );
}

/** 후보 한 종의 상태. 키가 아예 없으면 아직 요청이 돌고 있다는 뜻이다. */
type Judgment =
  | { state: "ok"; result: CohabitationResult }
  | { state: "failed" };

const FAILED: Judgment = { state: "failed" };

const LOADING_TEXT: ExplanationState = { state: "loading" };
const FAILED_TEXT: ExplanationState = { state: "failed" };

/**
 * `"36:3,40:2"` → `[{ speciesId: 36, count: 3 }, { speciesId: 40, count: 2 }]`
 *
 * 라우터 파라미터는 문자열뿐이라 형식을 직접 정한다. 짧게 유지하는 것이 목적이다 —
 * 여기 실리는 것은 질문이고, 답은 서버가 준다.
 *
 * 깨진 조각은 조용히 버린다. 파라미터는 사람이 손으로 만들 수 있는 값이라
 * 숫자가 아닌 것이 들어와도 화면이 죽으면 안 된다.
 */
function parsePicks(param?: string): { speciesId: number; count: number }[] {
  if (!param) return [];

  return param.split(",").flatMap((chunk) => {
    const [rawId, rawCount] = chunk.split(":");
    const speciesId = Number(rawId);
    const count = Number(rawCount);

    if (!Number.isInteger(speciesId) || speciesId <= 0) return [];
    if (!Number.isInteger(count) || count <= 0) return [];

    return [{ speciesId, count }];
  });
}

const styles = StyleSheet.create({
  screen: {
    paddingHorizontal: 16,
    paddingBottom: 32,
  },

  header: {
    flexDirection: "row",
    alignItems: "center",
    gap: 12,
    marginBottom: 16,
  },

  backBtn: {
    width: 40,
    height: 40,
    borderRadius: 20,
    borderWidth: 1,
    borderColor: colors.border,
    alignItems: "center",
    justifyContent: "center",
  },

  title: {
    fontSize: 20,
    fontFamily: "Pretendard-Bold",
    color: colors.text,
  },

  card: {
    backgroundColor: colors.bg,
    borderRadius: 16,
    borderWidth: 1,
    borderColor: colors.border,
    padding: 14,
    marginBottom: 24,
  },

  cardCentered: {
    alignItems: "center",
    gap: 10,
    paddingVertical: 32,
  },

  cardLabel: {
    fontSize: 16,
    fontFamily: "Pretendard-Bold",
    color: colors.aiSummaryText,
  },

  state: {
    alignItems: "center",
    gap: 10,
    paddingVertical: 40,
  },

  stateText: {
    fontSize: 13,
    color: colors.textMuted,
    textAlign: "center",
  },
});
