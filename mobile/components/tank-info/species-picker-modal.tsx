import { Ionicons } from "@expo/vector-icons";
import { Modal, Pressable, StyleSheet, View } from "react-native";

import { Text } from "@/components/text";
import { colors } from "@/constants/theme";
import { SPECIES_DB } from "@/constants/tank-info-mock";

export function SpeciesPickerModal({
  visible,
  selected,
  onSelect,
  onClose,
}: {
  visible: boolean;
  selected: string;
  onSelect: (species: string) => void;
  onClose: () => void;
}) {
  return (
    <Modal visible={visible} transparent animationType="fade" onRequestClose={onClose}>
      <Pressable style={styles.backdrop} onPress={onClose}>
        <Pressable style={styles.sheet} onPress={(e) => e.stopPropagation()}>
          <Text style={styles.title}>어종 선택</Text>

          {SPECIES_DB.map((name) => {
            const active = name === selected;
            return (
              <Pressable
                key={name}
                style={styles.row}
                onPress={() => {
                  onSelect(name);
                  onClose();
                }}
              >
                <Text style={[styles.rowLabel, active && styles.rowLabelActive]}>
                  {name}
                </Text>
                {active && (
                  <Ionicons name="checkmark" size={18} color={colors.menuIconBg} />
                )}
              </Pressable>
            );
          })}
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
    paddingBottom: 32,
    maxHeight: "70%",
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
});
