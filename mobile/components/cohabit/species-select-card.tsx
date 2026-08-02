import { useMemo, useState } from "react";
import { Ionicons } from "@expo/vector-icons";
import { StyleSheet, TouchableOpacity, View } from "react-native";

import { Text } from "@/components/text";
import { colors } from "@/constants/theme";
import { Species } from "@/lib/api/species";

// 접혔을 때 보여줄 어종 수. 서버가 준 순서대로 앞에서부터 자른다.
const VISIBLE_SPECIES_COUNT = 8;

export function SpeciesSelectCard({
  species,
  selectedId,
  onSelect,
  count,
  onCountChange,
}: {
  species: Species[];
  selectedId: number | null;
  onSelect: (id: number) => void;
  count: number;
  onCountChange: (count: number) => void;
}) {
  const [expanded, setExpanded] = useState(false);

  // 접힌 상태에서도 이미 고른 어종은 항상 남긴다.
  // 안 그러면 골라놓고 접었을 때 사라진 것처럼 보인다.
  const visible = useMemo(() => {
    if (expanded) return species;
    return species.filter(
      (s, i) => i < VISIBLE_SPECIES_COUNT || s.speciesId === selectedId,
    );
  }, [species, expanded, selectedId]);

  const hiddenCount = species.length - visible.length;
  const selected = species.find((s) => s.speciesId === selectedId) ?? null;

  return (
    <View style={styles.card}>
      <Text style={styles.title}>합사 후보 선택</Text>

      <View style={styles.chipRow}>
        {visible.map((s) => {
          const focused = s.speciesId === selectedId;
          return (
            <TouchableOpacity
              key={s.speciesId}
              style={[styles.chip, focused && styles.chipActive]}
              activeOpacity={0.7}
              onPress={() => onSelect(s.speciesId)}
            >
              <Text
                style={[styles.chipText, focused && styles.chipTextActive]}
              >
                {s.commonName}
              </Text>
            </TouchableOpacity>
          );
        })}
        {species.length === 0 && (
          <Text style={styles.empty}>어종 목록을 불러오는 중이에요</Text>
        )}
      </View>

      {(expanded || hiddenCount > 0) && (
        <TouchableOpacity
          style={styles.expandBtn}
          activeOpacity={0.7}
          onPress={() => setExpanded((prev) => !prev)}
        >
          <Text style={styles.expandBtnText}>
            {expanded ? "접기" : `전체 보기 (${species.length}종)`}
          </Text>
          <Ionicons
            name={expanded ? "chevron-up" : "chevron-down"}
            size={14}
            color={colors.menuIconBg}
          />
        </TouchableOpacity>
      )}

      {selected && (
        <>
          {selected.careNote && (
            <Text style={styles.note}>{selected.careNote}</Text>
          )}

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

  chipRow: {
    flexDirection: "row",
    flexWrap: "wrap",
    gap: 8,
  },

  expandBtn: {
    flexDirection: "row",
    alignItems: "center",
    justifyContent: "center",
    gap: 4,
    paddingVertical: 10,
  },

  expandBtnText: {
    fontSize: 13,
    fontFamily: "Pretendard-SemiBold",
    color: colors.menuIconBg,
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
