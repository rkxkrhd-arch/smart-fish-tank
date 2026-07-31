import { useRouter } from "expo-router";
import { useMemo, useState } from "react";
import {
  ScrollView,
  StyleSheet,
  TextInput,
  TouchableOpacity,
  View,
} from "react-native";
import { useSafeAreaInsets } from "react-native-safe-area-context";

import { Text } from "@/components/text";
import { colors } from "@/constants/theme";
import {
  DEFAULT_CAPACITY,
  DEFAULT_SALINITY,
  DEFAULT_SELECTED_SPECIES_IDS,
  DEFAULT_SPECIES_COUNTS,
  ONBOARDING_SPECIES,
} from "@/constants/onboarding-mock";

export default function OnboardingScreen() {
  const router = useRouter();
  const insets = useSafeAreaInsets();

  const [salinity, setSalinity] = useState(DEFAULT_SALINITY);
  const [capacity, setCapacity] = useState(DEFAULT_CAPACITY);
  const [selectedIds, setSelectedIds] = useState<string[]>(
    DEFAULT_SELECTED_SPECIES_IDS
  );
  const [counts, setCounts] = useState<Record<string, number>>(
    DEFAULT_SPECIES_COUNTS
  );

  const toggleSpecies = (id: string) => {
    setSelectedIds((prev) =>
      prev.includes(id) ? prev.filter((sid) => sid !== id) : [...prev, id]
    );
    setCounts((prev) => (prev[id] ? prev : { ...prev, [id]: 1 }));
  };

  const changeCount = (id: string, delta: number) => {
    setCounts((prev) => ({
      ...prev,
      [id]: Math.max(1, (prev[id] ?? 1) + delta),
    }));
  };

  const selectedSpecies = useMemo(
    () => ONBOARDING_SPECIES.filter((s) => selectedIds.includes(s.id)),
    [selectedIds]
  );

  const handleSubmit = () => {
    // TODO: 백엔드 연동 시 여기서 어항 등록 API를 호출하고 응답 후 이동하도록 교체.
    router.replace("/(tabs)");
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
        <View style={[styles.card, styles.cardHalf]}>
          <View style={styles.cardHeaderRow}>
            <Text style={styles.label}>염도</Text>
          </View>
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

        <View style={[styles.card, styles.cardHalf]}>
          <View style={styles.cardHeaderRow}>
            <Text style={styles.label}>수조 용량</Text>
          </View>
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
      <View style={styles.chipRow}>
        {ONBOARDING_SPECIES.map((s) => {
          const active = selectedIds.includes(s.id);
          return (
            <TouchableOpacity
              key={s.id}
              style={[styles.chip, active && styles.chipActive]}
              activeOpacity={0.7}
              onPress={() => toggleSpecies(s.id)}
            >
              <Text style={[styles.chipText, active && styles.chipTextActive]}>
                {s.name}
              </Text>
            </TouchableOpacity>
          );
        })}
      </View>

      <View style={styles.sectionHeaderRow}>
        <Text style={styles.sectionTitle}>마리 수 설정</Text>
        <Text style={styles.hint}>선택한 어종만 표시돼요</Text>
      </View>
      {selectedSpecies.length === 0 ? (
        <Text style={styles.empty}>어종을 먼저 선택해주세요</Text>
      ) : (
        <View style={styles.countCard}>
          {selectedSpecies.map((s, i) => (
            <View key={s.id}>
              {i > 0 && <View style={styles.divider} />}
              <View style={styles.countRow}>
                <Text style={styles.countLabel}>{s.name}</Text>
                <View style={styles.stepper}>
                  <TouchableOpacity
                    style={styles.stepBtn}
                    activeOpacity={0.7}
                    onPress={() => changeCount(s.id, -1)}
                  >
                    <Text style={styles.stepBtnTextMinus}>−</Text>
                  </TouchableOpacity>
                  <Text style={styles.countValue}>{counts[s.id] ?? 1}</Text>
                  <TouchableOpacity
                    style={[styles.stepBtn, styles.stepBtnPlus]}
                    activeOpacity={0.7}
                    onPress={() => changeCount(s.id, 1)}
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
        style={styles.submitBtn}
        activeOpacity={0.7}
        onPress={handleSubmit}
      >
        <Text style={styles.submitBtnText}>입력 완료</Text>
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
    backgroundColor: colors.bg,
    borderWidth: 1,
    borderColor: colors.border,
    borderRadius: 16,
    padding: 16,
  },

  cardHalf: {
    flex: 1,
  },

  cardHeaderRow: {
    flexDirection: "row",
    justifyContent: "space-between",
    alignItems: "center",
    marginBottom: 12,
  },

  label: {
    fontSize: 14,
    fontFamily: "Pretendard-SemiBold",
    color: colors.iconDark,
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
    marginBottom: 24,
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

  submitBtnText: {
    fontSize: 15,
    fontFamily: "Pretendard-SemiBold",
    color: colors.white,
  },
});
