import { Ionicons } from "@expo/vector-icons";
import { useMemo, useState } from "react";
import {
  ScrollView,
  StyleSheet,
  TextInput,
  TouchableOpacity,
  View,
} from "react-native";

import { Text } from "@/components/text";
import { colors } from "@/constants/theme";
import { Species } from "@/lib/api/species";

/**
 * 어종 선택 그리드.
 *
 * 도감이 44종이라 칩을 한 줄씩 흘려보내면 화면을 한참 내려야 하고,
 * "전체 보기"로 펼치면 아래 입력 항목이 저 멀리 밀려난다.
 * 검색으로 좁히고 2열 그리드로 훑게 한다.
 *
 * 목록은 화면 전체가 아니라 이 상자 안에서만 스크롤된다(LIST_HEIGHT 고정).
 * 그래야 검색창과 아래 항목이 제자리에 남는다.
 *
 * 온보딩(여러 종)과 합사(한 종)가 같이 쓰므로 선택은 항상 배열로 받는다.
 */

const LIST_HEIGHT = 232;

export function SpeciesGrid({
  species,
  selectedIds,
  onToggle,
}: {
  species: Species[];
  selectedIds: number[];
  onToggle: (id: number) => void;
}) {
  const [query, setQuery] = useState("");

  const filtered = useMemo(() => {
    const q = query.trim().toLowerCase();
    if (q === "") return species;

    // 학명으로도 찾을 수 있게 한다. 도감에서 옮겨적는 사람이 있다.
    return species.filter(
      (s) =>
        s.commonName.toLowerCase().includes(q) ||
        (s.scientificName ?? "").toLowerCase().includes(q),
    );
  }, [species, query]);

  // 2열로 나눠 담는다. 44개뿐이라 FlatList 가상화까지 갈 이유가 없고,
  // 부모가 ScrollView 라 중첩 경고도 피할 수 있다.
  const rows = useMemo(() => {
    const out: Species[][] = [];
    for (let i = 0; i < filtered.length; i += 2) {
      out.push(filtered.slice(i, i + 2));
    }
    return out;
  }, [filtered]);

  return (
    <View>
      <View style={styles.searchBox}>
        <Ionicons name="search" size={16} color={colors.textMuted} />
        <TextInput
          style={styles.searchInput}
          value={query}
          onChangeText={setQuery}
          placeholder="어종 이름으로 검색"
          placeholderTextColor={colors.textFaint}
          autoCorrect={false}
          returnKeyType="search"
        />
        {query !== "" && (
          <TouchableOpacity onPress={() => setQuery("")} hitSlop={8}>
            <Ionicons name="close-circle" size={16} color={colors.textMuted} />
          </TouchableOpacity>
        )}
      </View>

      <View style={styles.listBox}>
        {rows.length === 0 ? (
          <View style={styles.emptyBox}>
            <Text style={styles.empty}>
              {species.length === 0
                ? "어종 목록을 불러오는 중이에요"
                : `'${query.trim()}' 에 맞는 어종이 없어요`}
            </Text>
          </View>
        ) : (
          <ScrollView
            nestedScrollEnabled
            keyboardShouldPersistTaps="handled"
            showsVerticalScrollIndicator
            contentContainerStyle={styles.listContent}
          >
            {rows.map((row, i) => (
              <View key={i} style={styles.row}>
                {row.map((s) => {
                  const active = selectedIds.includes(s.speciesId);
                  return (
                    <TouchableOpacity
                      key={s.speciesId}
                      style={[styles.cell, active && styles.cellActive]}
                      activeOpacity={0.7}
                      onPress={() => onToggle(s.speciesId)}
                    >
                      <Text
                        style={[
                          styles.cellText,
                          active && styles.cellTextActive,
                        ]}
                        numberOfLines={1}
                      >
                        {s.commonName}
                      </Text>
                    </TouchableOpacity>
                  );
                })}
                {/* 홀수로 끝나면 마지막 칸이 가로로 늘어나지 않게 자리만 채운다. */}
                {row.length === 1 && <View style={styles.cellSpacer} />}
              </View>
            ))}
          </ScrollView>
        )}
      </View>
    </View>
  );
}

const styles = StyleSheet.create({
  searchBox: {
    flexDirection: "row",
    alignItems: "center",
    gap: 8,
    backgroundColor: colors.bg,
    borderWidth: 1,
    borderColor: colors.border,
    borderRadius: 12,
    paddingHorizontal: 12,
    height: 42,
    marginBottom: 10,
  },

  searchInput: {
    flex: 1,
    fontSize: 13,
    fontFamily: "Pretendard-Medium",
    color: colors.text,
    padding: 0,
  },

  listBox: {
    height: LIST_HEIGHT,
    borderWidth: 1,
    borderColor: colors.border,
    borderRadius: 12,
    overflow: "hidden",
  },

  listContent: {
    padding: 8,
    gap: 8,
  },

  row: {
    flexDirection: "row",
    gap: 8,
  },

  cell: {
    flex: 1,
    backgroundColor: colors.bg,
    borderWidth: 1,
    borderColor: colors.border,
    borderRadius: 10,
    paddingHorizontal: 12,
    paddingVertical: 11,
  },

  cellActive: {
    backgroundColor: colors.menuIconBg,
    borderColor: colors.menuIconBg,
  },

  cellSpacer: {
    flex: 1,
  },

  cellText: {
    fontSize: 13,
    fontFamily: "Pretendard-SemiBold",
    color: colors.text,
  },

  cellTextActive: {
    color: colors.white,
  },

  emptyBox: {
    flex: 1,
    alignItems: "center",
    justifyContent: "center",
    paddingHorizontal: 16,
  },

  empty: {
    fontSize: 12,
    fontFamily: "Pretendard-Medium",
    color: colors.textMuted,
    textAlign: "center",
  },
});
