import { useMemo, useState } from "react";
import { Ionicons } from "@expo/vector-icons";
import { StyleSheet, TextInput, TouchableOpacity, View } from "react-native";

import { Text } from "@/components/text";
import { colors } from "@/constants/theme";
import { CANDIDATE_SPECIES } from "@/constants/cohabit-mock";

export function SpeciesSelectCard({
  selectedId,
  onSelect,
  count,
  onCountChange,
}: {
  selectedId: string | null;
  onSelect: (id: string) => void;
  count: number;
  onCountChange: (count: number) => void;
}) {
  const [query, setQuery] = useState("");

  const filtered = useMemo(
    () => CANDIDATE_SPECIES.filter((s) => s.name.includes(query.trim())),
    [query],
  );

  const selected = CANDIDATE_SPECIES.find((s) => s.id === selectedId) ?? null;

  return (
    <View style={styles.card}>
      <Text style={styles.title}>합사 후보 선택</Text>

      <View style={styles.searchBox}>
        <Ionicons name="search-outline" size={16} color={colors.textMuted} />
        <TextInput
          style={styles.searchInput}
          placeholder="물고기 이름 검색"
          placeholderTextColor={colors.textMuted}
          value={query}
          onChangeText={setQuery}
        />
      </View>

      <View style={styles.chipRow}>
        {filtered.map((s) => {
          const focused = s.id === selectedId;
          return (
            <TouchableOpacity
              key={s.id}
              style={[styles.chip, focused && styles.chipActive]}
              activeOpacity={0.7}
              onPress={() => onSelect(s.id)}
            >
              <Text
                style={[styles.chipText, focused && styles.chipTextActive]}
              >
                {s.name}
              </Text>
            </TouchableOpacity>
          );
        })}
        {filtered.length === 0 && (
          <Text style={styles.empty}>검색 결과가 없어요</Text>
        )}
      </View>

      {selected && (
        <>
          <Text style={styles.note}>{selected.note}</Text>

          <View style={styles.divider} />

          <View style={styles.stepperRow}>
            <Text style={styles.stepperLabel}>마릿수</Text>
            <View style={styles.stepper}>
              <TouchableOpacity
                activeOpacity={0.7}
                disabled={count <= 1}
                onPress={() => onCountChange(Math.max(1, count - 1))}
              >
                <Ionicons
                  name="remove-circle-outline"
                  size={26}
                  color={count <= 1 ? colors.offBorder : colors.iconDark}
                />
              </TouchableOpacity>

              <Text style={styles.stepperValue}>{count}마리</Text>

              <TouchableOpacity
                activeOpacity={0.7}
                disabled={count >= 20}
                onPress={() => onCountChange(Math.min(20, count + 1))}
              >
                <Ionicons
                  name="add-circle-outline"
                  size={26}
                  color={count >= 20 ? colors.offBorder : colors.iconDark}
                />
              </TouchableOpacity>
            </View>
          </View>
        </>
      )}
    </View>
  );
}

const styles = StyleSheet.create({
  card: {
    backgroundColor: colors.bg,
    borderRadius: 16,
    borderWidth: 1,
    borderColor: colors.border,
    padding: 14,
    marginBottom: 12,
  },

  title: {
    fontSize: 16,
    fontFamily: "Pretendard-Bold",
    color: colors.aiSummaryText,
    marginBottom: 12,
  },

  searchBox: {
    flexDirection: "row",
    alignItems: "center",
    gap: 8,
    backgroundColor: colors.tankStatBg,
    borderRadius: 12,
    paddingHorizontal: 12,
    paddingVertical: 10,
    marginBottom: 12,
  },

  searchInput: {
    flex: 1,
    fontSize: 13,
    fontFamily: "Pretendard-Regular",
    color: colors.text,
    padding: 0,
  },

  chipRow: {
    flexDirection: "row",
    flexWrap: "wrap",
    gap: 8,
  },

  chip: {
    backgroundColor: colors.tankThumbBg,
    borderRadius: 16,
    paddingHorizontal: 12,
    paddingVertical: 8,
  },

  chipActive: {
    backgroundColor: colors.text,
  },

  chipText: {
    fontSize: 12,
    fontFamily: "Pretendard-SemiBold",
    color: colors.aiSummaryText,
  },

  chipTextActive: {
    color: colors.white,
  },

  empty: {
    fontSize: 12,
    color: colors.textMuted,
    paddingVertical: 4,
  },

  note: {
    fontSize: 12,
    color: colors.textMuted,
    marginTop: 12,
  },

  divider: {
    height: 1,
    backgroundColor: colors.border,
    marginTop: 12,
  },

  stepperRow: {
    flexDirection: "row",
    justifyContent: "space-between",
    alignItems: "center",
    paddingTop: 14,
  },

  stepperLabel: {
    fontSize: 13,
    fontFamily: "Pretendard-SemiBold",
    color: colors.aiSummaryText,
  },

  stepper: {
    flexDirection: "row",
    alignItems: "center",
    gap: 12,
  },

  stepperValue: {
    fontSize: 14,
    fontFamily: "Pretendard-Bold",
    color: colors.text,
    minWidth: 44,
    textAlign: "center",
  },
});
