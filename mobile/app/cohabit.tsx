import { useEffect, useState } from "react";
import { Ionicons } from "@expo/vector-icons";
import { useRouter } from "expo-router";
import { ScrollView, StyleSheet, TouchableOpacity, View } from "react-native";
import { useSafeAreaInsets } from "react-native-safe-area-context";

import { Text } from "@/components/text";
import { colors } from "@/constants/theme";
import { LivestockSummaryCard } from "@/components/cohabit/livestock-summary-card";
import { SpeciesSelectCard } from "@/components/cohabit/species-select-card";
import { getSpeciesList, Species } from "@/lib/api/species";

/**
 * 합사 후보를 고르는 화면. **판정 결과는 여기서 그리지 않는다** —
 * `app/cohabit/result.tsx` 로 넘긴다(그 파일 상단에 이유가 적혀 있다).
 */
export default function CohabitScreen() {
  const router = useRouter();
  const insets = useSafeAreaInsets();

  const [species, setSpecies] = useState<Species[]>([]);
  const [selectedIds, setSelectedIds] = useState<number[]>([]);
  const [counts, setCounts] = useState<Record<number, number>>({});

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
  };

  const handleCountChange = (id: number, count: number) => {
    setCounts((prev) => ({ ...prev, [id]: count }));
  };

  /**
   * 고른 것만 넘기고 판정은 결과 화면이 만든다.
   *
   * 도감 순서(`selectedSpecies`)를 그대로 실어 결과 카드 순서가 선택 화면과 같게 한다 —
   * 고른 순서로 넘기면 후보를 껐다 켤 때마다 결과 순서가 바뀐다.
   */
  const handleCheck = () => {
    if (selectedSpecies.length === 0) return;

    const items = selectedSpecies
      .map((s) => `${s.speciesId}:${counts[s.speciesId] ?? 1}`)
      .join(",");

    router.push({ pathname: "/cohabit/result", params: { items } });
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
        disabled={!canCheck}
        onPress={handleCheck}
      >
        <Text style={[styles.ctaText, !canCheck && styles.ctaTextDisabled]}>
          확인하기
        </Text>
      </TouchableOpacity>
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
});
