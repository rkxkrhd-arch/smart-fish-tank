import { Ionicons } from "@expo/vector-icons";
import { useRouter } from "expo-router";
import { useEffect, useMemo, useState } from "react";
import {
  ActivityIndicator,
  Alert,
  ScrollView,
  StyleSheet,
  TextInput,
  TouchableOpacity,
  View,
} from "react-native";
import { useSafeAreaInsets } from "react-native-safe-area-context";

import { Text } from "@/components/text";
import { colors } from "@/constants/theme";
import { getSpeciesList, Species } from "@/lib/api/species";
import { createUser } from "@/lib/api/user";
import { markAppEntered } from "@/lib/app-entry";
import { saveSession } from "@/lib/storage";
import {
  DEFAULT_CAPACITY,
  DEFAULT_SALINITY,
} from "@/constants/onboarding-defaults";

// 접혔을 때 보여줄 어종 수. 서버가 준 순서대로 앞에서부터 자른다.
// 어떤 어종이 앞에 올지는 DB 순서가 정한다 — 앱에 이름·id를 박지 않기 위해서다.
const VISIBLE_SPECIES_COUNT = 8;

export default function OnboardingScreen() {
  const router = useRouter();
  const insets = useSafeAreaInsets();

  const [salinity, setSalinity] = useState(DEFAULT_SALINITY);
  const [capacity, setCapacity] = useState(DEFAULT_CAPACITY);

  // 어종 목록은 서버에서 받는다. speciesId가 환경마다 달라 앱에 박을 수 없다.
  const [speciesList, setSpeciesList] = useState<Species[] | null>(null);
  const [speciesFailed, setSpeciesFailed] = useState(false);

  // 선택 상태는 speciesId(숫자)로 관리한다. 서버에 그대로 보내는 값이다.
  const [selectedIds, setSelectedIds] = useState<number[]>([]);
  const [counts, setCounts] = useState<Record<number, number>>({});
  const [expanded, setExpanded] = useState(false);
  const [submitting, setSubmitting] = useState(false);

  // 이 화면이 그려진 뒤에 스플래시를 내린다. 그래야 중간에 빈 화면이 안 보인다.
  useEffect(() => {
    markAppEntered("onboarding");
  }, []);

  useEffect(() => {
    let cancelled = false;

    (async () => {
      const result = await getSpeciesList();
      if (cancelled) return;

      if (result.ok) {
        setSpeciesList(result.species);
      } else {
        setSpeciesFailed(true);
      }
    })();

    return () => {
      cancelled = true;
    };
  }, []);

  const toggleSpecies = (id: number) => {
    setSelectedIds((prev) =>
      prev.includes(id) ? prev.filter((sid) => sid !== id) : [...prev, id]
    );
    setCounts((prev) => (prev[id] ? prev : { ...prev, [id]: 1 }));
  };

  const changeCount = (id: number, delta: number) => {
    setCounts((prev) => ({
      ...prev,
      [id]: Math.max(1, (prev[id] ?? 1) + delta),
    }));
  };

  const selectedSpecies = useMemo(
    () => (speciesList ?? []).filter((s) => selectedIds.includes(s.speciesId)),
    [speciesList, selectedIds]
  );

  // 접힌 상태에서 보여줄 목록.
  //
  // 앞 VISIBLE_SPECIES_COUNT개에 더해, 뒤쪽이라도 이미 고른 어종은 항상 남긴다.
  // 안 그러면 골라놓고 접었을 때 사라진 것처럼 보인다.
  const visibleSpecies = useMemo(() => {
    if (speciesList === null) return [];
    if (expanded) return speciesList;

    return speciesList.filter(
      (s, i) =>
        i < VISIBLE_SPECIES_COUNT || selectedIds.includes(s.speciesId),
    );
  }, [speciesList, expanded, selectedIds]);

  const hiddenCount = (speciesList?.length ?? 0) - visibleSpecies.length;

  const handleSubmit = async () => {
    if (submitting) return;

    const salinityValue = Number(salinity);
    const capacityValue = Number(capacity);

    if (!Number.isFinite(salinityValue) || salinityValue <= 0) {
      Alert.alert("염도를 확인해주세요", "숫자로 입력해주세요. 예: 1.023");
      return;
    }

    if (!Number.isInteger(capacityValue) || capacityValue <= 0) {
      Alert.alert("수조 용량을 확인해주세요", "리터 단위 숫자로 입력해주세요.");
      return;
    }

    if (selectedSpecies.length === 0) {
      Alert.alert("어종을 선택해주세요", "최소 한 종은 선택해야 합니다.");
      return;
    }

    setSubmitting(true);

    const result = await createUser({
      salinity: salinityValue,
      volumeLiter: capacityValue,
      livestock: selectedSpecies.map((s) => ({
        speciesId: s.speciesId,
        quantity: counts[s.speciesId] ?? 1,
      })),
    });

    if (!result.ok) {
      setSubmitting(false);
      Alert.alert(
        "등록에 실패했어요",
        "네트워크 상태를 확인하고 다시 시도해주세요.",
      );
      return;
    }

    // 저장에 실패하면 다음 실행에서 온보딩이 또 뜬다.
    // 조용히 넘어가면 원인을 못 찾으므로 여기서 멈추고 알린다.
    try {
      await saveSession(result.session);
    } catch (error) {
      console.warn("등록 정보 저장에 실패했습니다.", error);
      setSubmitting(false);
      Alert.alert(
        "저장에 실패했어요",
        "다시 시도해주세요. 계속되면 앱을 재설치해주세요.",
      );
      return;
    }

    router.replace("/(tabs)/home");
  };

  return (
    <ScrollView
      style={{ backgroundColor: colors.bg }}
      contentContainerStyle={[
        styles.screen,
        { paddingTop: insets.top + 16, paddingBottom: insets.bottom + 32 },
      ]}
    >
      <Text style={styles.title}>정보 입력</Text>
      <Text style={styles.subtitle}>우리 집 수조 정보를 알려주세요</Text>

      <View style={styles.cardRow}>
        <View style={styles.card}>
          <Text style={styles.label}>염도</Text>
          <View style={styles.inputBox}>
            <TextInput
              style={styles.inputValue}
              value={salinity}
              onChangeText={setSalinity}
              keyboardType="decimal-pad"
            />
            <Text style={styles.inputUnit}>SG</Text>
          </View>
        </View>

        <View style={styles.card}>
          <Text style={styles.label}>수조 용량</Text>
          <View style={styles.inputBox}>
            <TextInput
              style={styles.inputValue}
              value={capacity}
              onChangeText={setCapacity}
              keyboardType="number-pad"
            />
            <Text style={styles.inputUnit}>L</Text>
          </View>
        </View>
      </View>

      <View style={styles.sectionHeaderRow}>
        <Text style={styles.sectionTitle}>어종 선택</Text>
        <Text style={styles.selectedCount}>{selectedIds.length}종 선택됨</Text>
      </View>
      {speciesFailed ? (
        <Text style={styles.empty}>
          어종 목록을 불러오지 못했어요. 네트워크를 확인하고 앱을 다시 켜주세요.
        </Text>
      ) : speciesList === null ? (
        <ActivityIndicator style={styles.speciesLoading} color={colors.iconDark} />
      ) : (
        <>
          <View style={styles.chipRow}>
            {visibleSpecies.map((s) => {
              const active = selectedIds.includes(s.speciesId);
              return (
                <TouchableOpacity
                  key={s.speciesId}
                  style={[styles.chip, active && styles.chipActive]}
                  activeOpacity={0.7}
                  onPress={() => toggleSpecies(s.speciesId)}
                >
                  <Text
                    style={[styles.chipText, active && styles.chipTextActive]}
                  >
                    {s.commonName}
                  </Text>
                </TouchableOpacity>
              );
            })}
          </View>

          {(expanded || hiddenCount > 0) && (
            <TouchableOpacity
              style={styles.expandBtn}
              activeOpacity={0.7}
              onPress={() => setExpanded((prev) => !prev)}
            >
              <Text style={styles.expandBtnText}>
                {expanded
                  ? "접기"
                  : `전체 보기 (${speciesList.length}종)`}
              </Text>
              <Ionicons
                name={expanded ? "chevron-up" : "chevron-down"}
                size={14}
                color={colors.menuIconBg}
              />
            </TouchableOpacity>
          )}
        </>
      )}

      <View style={styles.sectionHeaderRow}>
        <Text style={styles.sectionTitle}>마리 수 설정</Text>
        <Text style={styles.hint}>선택한 어종만 표시돼요</Text>
      </View>
      {selectedSpecies.length === 0 ? (
        <Text style={styles.empty}>어종을 먼저 선택해주세요</Text>
      ) : (
        <View style={styles.countCard}>
          {selectedSpecies.map((s, i) => (
            <View key={s.speciesId}>
              {i > 0 && <View style={styles.divider} />}
              <View style={styles.countRow}>
                <Text style={styles.countLabel}>{s.commonName}</Text>
                <View style={styles.stepper}>
                  <TouchableOpacity
                    style={styles.stepBtn}
                    activeOpacity={0.7}
                    onPress={() => changeCount(s.speciesId, -1)}
                  >
                    <Text style={styles.stepBtnTextMinus}>−</Text>
                  </TouchableOpacity>
                  <Text style={styles.countValue}>
                    {counts[s.speciesId] ?? 1}
                  </Text>
                  <TouchableOpacity
                    style={[styles.stepBtn, styles.stepBtnPlus]}
                    activeOpacity={0.7}
                    onPress={() => changeCount(s.speciesId, 1)}
                  >
                    <Text style={styles.stepBtnTextPlus}>+</Text>
                  </TouchableOpacity>
                </View>
              </View>
            </View>
          ))}
        </View>
      )}

      <Text style={styles.helper}>입력한 정보는 나중에 언제든 변경할 수 있어요</Text>

      <TouchableOpacity
        style={[styles.submitBtn, submitting && styles.submitBtnDisabled]}
        activeOpacity={0.7}
        onPress={handleSubmit}
        disabled={submitting}
      >
        {submitting ? (
          <ActivityIndicator color={colors.white} />
        ) : (
          <Text style={styles.submitBtnText}>입력 완료</Text>
        )}
      </TouchableOpacity>
    </ScrollView>
  );
}

const styles = StyleSheet.create({
  screen: {
    paddingHorizontal: 16,
  },

  title: {
    fontSize: 24,
    fontFamily: "Pretendard-Bold",
    color: colors.text,
    marginBottom: 4,
  },

  subtitle: {
    fontSize: 14,
    fontFamily: "Pretendard-Medium",
    color: colors.textSubtle,
    marginBottom: 20,
  },

  cardRow: {
    flexDirection: "row",
    gap: 12,
    marginBottom: 24,
  },

  card: {
    flex: 1,
    backgroundColor: colors.bg,
    borderWidth: 1,
    borderColor: colors.border,
    borderRadius: 16,
    padding: 16,
  },

  label: {
    fontSize: 14,
    fontFamily: "Pretendard-SemiBold",
    color: colors.iconDark,
    marginBottom: 12,
  },

  hint: {
    fontSize: 11,
    fontFamily: "Pretendard-Medium",
    color: colors.textFaint,
  },

  inputBox: {
    flexDirection: "row",
    alignItems: "center",
    justifyContent: "space-between",
    backgroundColor: colors.inputBg,
    borderWidth: 1,
    borderColor: colors.border,
    borderRadius: 12,
    paddingHorizontal: 16,
    paddingVertical: 14,
  },

  inputValue: {
    flex: 1,
    fontSize: 20,
    fontFamily: "Pretendard-Bold",
    color: colors.iconDark,
    padding: 0,
  },

  inputUnit: {
    fontSize: 13,
    fontFamily: "Pretendard-SemiBold",
    color: colors.textFaint,
  },

  sectionHeaderRow: {
    flexDirection: "row",
    justifyContent: "space-between",
    alignItems: "center",
    marginBottom: 12,
  },

  sectionTitle: {
    fontSize: 16,
    fontFamily: "Pretendard-Bold",
    color: colors.iconDark,
  },

  selectedCount: {
    fontSize: 12,
    fontFamily: "Pretendard-SemiBold",
    color: colors.menuIconBg,
  },

  chipRow: {
    flexDirection: "row",
    flexWrap: "wrap",
    gap: 8,
    marginBottom: 12,
  },

  expandBtn: {
    flexDirection: "row",
    alignItems: "center",
    justifyContent: "center",
    gap: 4,
    paddingVertical: 10,
    marginBottom: 16,
  },

  expandBtnText: {
    fontSize: 13,
    fontFamily: "Pretendard-SemiBold",
    color: colors.menuIconBg,
  },

  chip: {
    backgroundColor: colors.bg,
    borderWidth: 1,
    borderColor: colors.border,
    borderRadius: 20,
    paddingHorizontal: 16,
    paddingVertical: 10,
  },

  chipActive: {
    backgroundColor: colors.menuIconBg,
    borderColor: colors.menuIconBg,
  },

  chipText: {
    fontSize: 13,
    fontFamily: "Pretendard-SemiBold",
    color: colors.text,
  },

  chipTextActive: {
    color: colors.white,
  },

  empty: {
    fontSize: 12,
    color: colors.textFaint,
    marginBottom: 24,
  },

  speciesLoading: {
    marginBottom: 24,
  },

  countCard: {
    backgroundColor: colors.bg,
    borderWidth: 1,
    borderColor: colors.border,
    borderRadius: 16,
    paddingHorizontal: 16,
    marginBottom: 20,
  },

  divider: {
    height: 1,
    backgroundColor: colors.border,
  },

  countRow: {
    flexDirection: "row",
    justifyContent: "space-between",
    alignItems: "center",
    paddingVertical: 14,
  },

  countLabel: {
    fontSize: 14,
    fontFamily: "Pretendard-SemiBold",
    color: colors.iconDark,
  },

  stepper: {
    flexDirection: "row",
    alignItems: "center",
    gap: 12,
  },

  stepBtn: {
    width: 32,
    height: 32,
    borderRadius: 16,
    backgroundColor: colors.inputBg,
    borderWidth: 1,
    borderColor: colors.border,
    alignItems: "center",
    justifyContent: "center",
  },

  stepBtnPlus: {
    backgroundColor: colors.iconDark,
    borderColor: colors.iconDark,
  },

  stepBtnTextMinus: {
    fontSize: 16,
    fontFamily: "Pretendard-Bold",
    color: colors.textSubtle,
  },

  stepBtnTextPlus: {
    fontSize: 16,
    fontFamily: "Pretendard-Bold",
    color: colors.white,
  },

  countValue: {
    fontSize: 16,
    fontFamily: "Pretendard-Bold",
    color: colors.iconDark,
    minWidth: 16,
    textAlign: "center",
  },

  helper: {
    fontSize: 12,
    fontFamily: "Pretendard-Medium",
    color: colors.textFaint,
    textAlign: "center",
    marginBottom: 20,
  },

  submitBtn: {
    height: 52,
    borderRadius: 14,
    backgroundColor: colors.iconDark,
    alignItems: "center",
    justifyContent: "center",
  },

  submitBtnDisabled: {
    opacity: 0.6,
  },

  submitBtnText: {
    fontSize: 15,
    fontFamily: "Pretendard-SemiBold",
    color: colors.white,
  },
});
