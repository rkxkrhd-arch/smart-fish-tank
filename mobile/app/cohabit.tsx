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
  const [selectedId, setSelectedId] = useState<number | null>(null);
  const [count, setCount] = useState(1);
  const [loading, setLoading] = useState(false);
  const [result, setResult] = useState<CohabitationResult | null>(null);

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

  const selectedSpecies =
    species.find((s) => s.speciesId === selectedId) ?? null;

  const handleSelect = (id: number) => {
    setSelectedId(id);
    setCount(1);
    setResult(null);
  };

  const handleCheck = () => {
    if (!selectedSpecies) return;
    setLoading(true);
    setResult(null);
    // TODO: 백엔드 연동 시 GET /tanks/{tankId}/cohabitation 호출로 교체.
    //       지금 판정은 서버 도감의 aggression 값을 쓰지만 점수 계산은 앱이 임의로 한다.
    setTimeout(() => {
      setResult(getCohabitationResult(selectedSpecies, count, livestock ?? []));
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
        selectedId={selectedId}
        onSelect={handleSelect}
        count={count}
        onCountChange={setCount}
      />

      <TouchableOpacity
        style={[styles.ctaBtn, !selectedSpecies && styles.ctaBtnDisabled]}
        activeOpacity={0.8}
        disabled={!selectedSpecies || loading}
        onPress={handleCheck}
      >
        {loading ? (
          <ActivityIndicator color={colors.white} />
        ) : (
          <Text
            style={[
              styles.ctaText,
              !selectedSpecies && styles.ctaTextDisabled,
            ]}
          >
            확인하기
          </Text>
        )}
      </TouchableOpacity>

      {loading && (
        <Text style={styles.loadingHint}>
          AI가 어항 궁합을 분석하고 있어요...
        </Text>
      )}

      {result && selectedSpecies && (
        <CohabitResultCard
          speciesName={selectedSpecies.commonName}
          count={count}
          result={result}
        />
      )}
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
