import { Ionicons } from "@expo/vector-icons";
import { StyleSheet, TouchableOpacity, View } from "react-native";

import { SpeciesGrid } from "@/components/species-grid";
import { Text } from "@/components/text";
import { colors } from "@/constants/theme";
import { Species } from "@/lib/api/species";

/** 한 번에 넣어볼 수 있는 마릿수 상한. 그 이상은 합사 판단보다 여과 문제다. */
const MAX_COUNT = 20;

export function SpeciesSelectCard({
  species,
  selectedIds,
  onToggle,
  counts,
  onCountChange,
}: {
  species: Species[];
  selectedIds: number[];
  onToggle: (id: number) => void;
  counts: Record<number, number>;
  onCountChange: (id: number, count: number) => void;
}) {
  // 고른 순서가 아니라 도감 순서로 보여준다. 목록이 튀지 않는 쪽이 읽기 편하다.
  const selected = species.filter((s) => selectedIds.includes(s.speciesId));

  return (
    <View style={styles.card}>
      <View style={styles.titleRow}>
        <Text style={styles.title}>합사 후보 선택</Text>
        <Text style={styles.selectedName}>
          {selected.length === 0 ? "" : `${selected.length}종 선택됨`}
        </Text>
      </View>

      <SpeciesGrid
        species={species}
        selectedIds={selectedIds}
        onToggle={onToggle}
      />

      {selected.map((s, i) => {
        const count = counts[s.speciesId] ?? 1;
        return (
          <View key={s.speciesId}>
            <View style={styles.divider} />

            <View style={styles.stepperRow}>
              <View style={styles.stepperText}>
                <Text style={styles.stepperLabel}>{s.commonName}</Text>
                {/* 줄 수를 자르지 않는다. "합사 가능 / 주의" 같은 판단 근거가
                    노트 뒷부분에 있어서, 잘리면 정작 볼 말이 안 보인다. */}
                {s.careNote && <Text style={styles.note}>{s.careNote}</Text>}
              </View>

              <View style={styles.stepper}>
                <TouchableOpacity
                  activeOpacity={0.7}
                  disabled={count <= 1}
                  onPress={() => onCountChange(s.speciesId, count - 1)}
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
                  disabled={count >= MAX_COUNT}
                  onPress={() => onCountChange(s.speciesId, count + 1)}
                >
                  <Ionicons
                    name="add-circle-outline"
                    size={26}
                    color={count >= MAX_COUNT ? colors.offBorder : colors.iconDark}
                  />
                </TouchableOpacity>
              </View>
            </View>
          </View>
        );
      })}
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

  titleRow: {
    flexDirection: "row",
    alignItems: "baseline",
    justifyContent: "space-between",
    marginBottom: 12,
  },

  title: {
    fontSize: 16,
    fontFamily: "Pretendard-Bold",
    color: colors.aiSummaryText,
  },

  selectedName: {
    fontSize: 13,
    fontFamily: "Pretendard-SemiBold",
    color: colors.menuIconBg,
  },

  note: {
    fontSize: 12,
    color: colors.textMuted,
    marginTop: 4,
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
    gap: 12,
    paddingTop: 14,
  },

  stepperText: {
    flex: 1,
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
