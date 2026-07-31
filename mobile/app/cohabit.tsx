import { useState } from "react";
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
  CANDIDATE_SPECIES,
  CohabitationResult,
  getCohabitationResult,
} from "@/constants/cohabit-mock";
import { LivestockSummaryCard } from "@/components/cohabit/livestock-summary-card";
import { SpeciesSelectCard } from "@/components/cohabit/species-select-card";
import { CohabitResultCard } from "@/components/cohabit/result-card";

export default function CohabitScreen() {
  const router = useRouter();
  const insets = useSafeAreaInsets();

  const [selectedId, setSelectedId] = useState<string | null>(null);
  const [count, setCount] = useState(1);
  const [loading, setLoading] = useState(false);
  const [result, setResult] = useState<CohabitationResult | null>(null);

  const selectedSpecies =
    CANDIDATE_SPECIES.find((s) => s.id === selectedId) ?? null;

  const handleSelect = (id: string) => {
    setSelectedId(id);
    setCount(1);
    setResult(null);
  };

  const handleCheck = () => {
    if (!selectedSpecies) return;
    setLoading(true);
    setResult(null);
    // TODO: 백엔드 연동 시 GET /tanks/{tankId}/cohabitation?speciesId= 호출로 교체.
    setTimeout(() => {
      setResult(getCohabitationResult(selectedSpecies, count));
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
            AI 궁합 확인하기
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
          speciesName={selectedSpecies.name}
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
