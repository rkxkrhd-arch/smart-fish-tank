import { useEffect, useState } from "react";
import { Ionicons } from "@expo/vector-icons";
import { useRouter } from "expo-router";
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
import {
  CohabitationResult,
  getCohabitationResult,
} from "@/constants/cohabit-mock";
import { LivestockSummaryCard } from "@/components/cohabit/livestock-summary-card";
import { SpeciesSelectCard } from "@/components/cohabit/species-select-card";
import { CohabitResultCard } from "@/components/cohabit/result-card";
import { useLivestock } from "@/hooks/use-livestock";
import { getSpeciesList, Species } from "@/lib/api/species";

export default function CohabitScreen() {
  const router = useRouter();
  const insets = useSafeAreaInsets();
  const { items: livestock } = useLivestock();

  const [species, setSpecies] = useState<Species[]>([]);
  const [selectedIds, setSelectedIds] = useState<number[]>([]);
  const [counts, setCounts] = useState<Record<number, number>>({});
  const [loading, setLoading] = useState(false);

  // 종마다 판정이 따로 나온다. 어떤 종이 걸리는지 알아야 넣을지 말지 정할 수 있다.
  const [results, setResults] = useState<
    { species: Species; count: number; result: CohabitationResult }[] | null
  >(null);

  // 합사 후보는 서버 도감을 그대로 쓴다. speciesId가 환경마다 달라 앱에 박을 수 없다.
  useEffect(() => {
    let cancelled = false;

    (async () => {
      const res = await getSpeciesList();
      if (!cancelled && res.ok) setSpecies(res.species);
    })();

    return () => {
      cancelled = true;
    };
  }, []);

  const selectedSpecies = species.filter((s) =>
    selectedIds.includes(s.speciesId),
  );

  const canCheck = selectedSpecies.length > 0;

  const handleToggle = (id: number) => {
    setSelectedIds((prev) =>
      prev.includes(id) ? prev.filter((sid) => sid !== id) : [...prev, id],
    );
    setCounts((prev) => (prev[id] ? prev : { ...prev, [id]: 1 }));
    // 후보가 바뀌면 지난 판정은 더 이상 그 조합의 결과가 아니다.
    setResults(null);
  };

  const handleCountChange = (id: number, count: number) => {
    setCounts((prev) => ({ ...prev, [id]: count }));
    setResults(null);
  };

  const handleCheck = () => {
    if (selectedSpecies.length === 0) return;
    setLoading(true);
    setResults(null);
    // TODO: 백엔드 연동 시 GET /tanks/{tankId}/cohabitation 호출로 교체.
    //       지금 판정은 서버 도감의 aggression 값을 쓰지만 점수 계산은 앱이 임의로 한다.
    //       종끼리의 궁합도 아직 못 본다 — 각 후보를 내 어항과만 비교한다.
    setTimeout(() => {
      setResults(
        selectedSpecies.map((s) => ({
          species: s,
          count: counts[s.speciesId] ?? 1,
          result: getCohabitationResult(
            s,
            counts[s.speciesId] ?? 1,
            livestock ?? [],
          ),
        })),
      );
      setLoading(false);
    }, 900);
  };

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
        <Text style={styles.title}>합사 정보</Text>
      </View>

      <LivestockSummaryCard />

      <SpeciesSelectCard
        species={species}
        selectedIds={selectedIds}
        onToggle={handleToggle}
        counts={counts}
        onCountChange={handleCountChange}
      />

      <TouchableOpacity
        style={[styles.ctaBtn, !canCheck && styles.ctaBtnDisabled]}
        activeOpacity={0.8}
        disabled={!canCheck || loading}
        onPress={handleCheck}
      >
        {loading ? (
          <ActivityIndicator color={colors.white} />
        ) : (
          <Text style={[styles.ctaText, !canCheck && styles.ctaTextDisabled]}>
            확인하기
          </Text>
        )}
      </TouchableOpacity>

      {loading && (
        <Text style={styles.loadingHint}>
          AI가 어항 궁합을 분석하고 있어요...
        </Text>
      )}

      {results?.map((r) => (
        <CohabitResultCard
          key={r.species.speciesId}
          speciesName={r.species.commonName}
          count={r.count}
          result={r.result}
        />
      ))}
    </ScrollView>
  );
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

  ctaBtn: {
    backgroundColor: colors.text,
    borderRadius: 14,
    paddingVertical: 16,
    alignItems: "center",
    marginBottom: 8,
  },

  ctaBtnDisabled: {
    backgroundColor: colors.offTint,
  },

  ctaText: {
    fontSize: 15,
    fontFamily: "Pretendard-Bold",
    color: colors.white,
  },

  ctaTextDisabled: {
    color: colors.offIcon,
  },

  loadingHint: {
    fontSize: 12,
    color: colors.textMuted,
    textAlign: "center",
    marginBottom: 12,
  },
});
