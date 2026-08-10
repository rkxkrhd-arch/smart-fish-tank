import { Ionicons } from "@expo/vector-icons";
import { useEffect, useState } from "react";
import { Modal, Pressable, ScrollView, StyleSheet } from "react-native";
import { useSafeAreaInsets } from "react-native-safe-area-context";

import { Text } from "@/components/text";
import { colors } from "@/constants/theme";
import { getSpeciesList, Species } from "@/lib/api/species";

export function SpeciesPickerModal({
  visible,
  selected,
  onSelect,
  onClose,
}: {
  visible: boolean;
  selected: string;
  /** 이름만이 아니라 종 자체를 넘긴다 — 등록에 speciesId 가 필요하다. */
  onSelect: (species: Species) => void;
  onClose: () => void;
}) {
  // 어종 목록은 서버 도감을 쓴다. speciesId가 환경마다 달라 앱에 박을 수 없다.
  const [species, setSpecies] = useState<Species[]>([]);

  // 안드로이드는 앱이 시스템 바 아래까지 그린다(SDK 54 부터 edge-to-edge 가 기본).
  // 고정 여백만 두면 3버튼 내비게이션 바가 목록 마지막 줄을 덮는다.
  const insets = useSafeAreaInsets();

  useEffect(() => {
    if (!visible || species.length > 0) return;

    let cancelled = false;

    (async () => {
      const result = await getSpeciesList();
      if (!cancelled && result.ok) setSpecies(result.species);
    })();

    return () => {
      cancelled = true;
    };
  }, [visible, species.length]);

  return (
    <Modal visible={visible} transparent animationType="fade" onRequestClose={onClose}>
      <Pressable style={styles.backdrop} onPress={onClose}>
        <Pressable
          style={[styles.sheet, { paddingBottom: insets.bottom + 16 }]}
          onPress={(e) => e.stopPropagation()}
        >
          <Text style={styles.title}>어종 선택</Text>

          <ScrollView>
            {species.length === 0 && (
              <Text style={styles.empty}>어종 목록을 불러오는 중이에요</Text>
            )}

            {species.map((item) => {
              const active = item.commonName === selected;
              return (
                <Pressable
                  key={item.speciesId}
                  style={styles.row}
                  onPress={() => {
                    onSelect(item);
                    onClose();
                  }}
                >
                  <Text
                    style={[styles.rowLabel, active && styles.rowLabelActive]}
                  >
                    {item.commonName}
                  </Text>
                  {active && (
                    <Ionicons name="checkmark" size={18} color={colors.menuIconBg} />
                  )}
                </Pressable>
              );
            })}
          </ScrollView>
        </Pressable>
      </Pressable>
    </Modal>
  );
}

const styles = StyleSheet.create({
  backdrop: {
    flex: 1,
    backgroundColor: "rgba(0, 0, 0, 0.45)",
    justifyContent: "flex-end",
  },

  sheet: {
    backgroundColor: colors.bg,
    borderTopLeftRadius: 20,
    borderTopRightRadius: 20,
    paddingHorizontal: 16,
    paddingTop: 16,
    maxHeight: "70%",
    // paddingBottom 은 시스템 바 높이에 따라 달라서 컴포넌트에서 준다.
  },

  title: {
    fontSize: 16,
    fontFamily: "Pretendard-Bold",
    color: colors.text,
    marginBottom: 8,
  },

  row: {
    flexDirection: "row",
    alignItems: "center",
    justifyContent: "space-between",
    paddingVertical: 14,
    borderBottomWidth: 1,
    borderBottomColor: colors.border,
  },

  rowLabel: {
    fontSize: 15,
    color: colors.text,
  },

  rowLabelActive: {
    fontFamily: "Pretendard-SemiBold",
    color: colors.menuIconBg,
  },

  empty: {
    fontSize: 13,
    fontFamily: "Pretendard-Medium",
    color: colors.textMuted,
    paddingVertical: 20,
    textAlign: "center",
  },
});
