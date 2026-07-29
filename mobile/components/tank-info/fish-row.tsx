import { Ionicons } from "@expo/vector-icons";
import { useState } from "react";
import { StyleSheet, TextInput, TouchableOpacity, View } from "react-native";

import { Text } from "@/components/text";
import { colors } from "@/constants/theme";
import { FishEntry } from "@/constants/tank-info-mock";
import { SpeciesPickerModal } from "@/components/tank-info/species-picker-modal";

export function FishRow({
  entry,
  onChange,
  onRemove,
}: {
  entry: FishEntry;
  onChange: (next: FishEntry) => void;
  onRemove: () => void;
}) {
  const [pickerOpen, setPickerOpen] = useState(false);

  return (
    <View style={styles.row}>
      <TouchableOpacity
        style={styles.speciesBtn}
        activeOpacity={0.7}
        onPress={() => setPickerOpen(true)}
      >
        <Text style={styles.speciesText} numberOfLines={1}>
          {entry.species}
        </Text>
        <Ionicons name="chevron-down" size={16} color={colors.textMuted} />
      </TouchableOpacity>

      <View style={styles.countBox}>
        <TextInput
          style={styles.countInput}
          value={String(entry.count)}
          keyboardType="number-pad"
          maxLength={3}
          onChangeText={(text) => {
            const n = parseInt(text.replace(/[^0-9]/g, ""), 10);
            onChange({ ...entry, count: Number.isNaN(n) ? 0 : n });
          }}
        />
        <Text style={styles.countUnit}>마리</Text>
      </View>

      <TouchableOpacity style={styles.removeBtn} activeOpacity={0.7} onPress={onRemove}>
        <Ionicons name="close" size={18} color={colors.textMuted} />
      </TouchableOpacity>

      <SpeciesPickerModal
        visible={pickerOpen}
        selected={entry.species}
        onSelect={(species) => onChange({ ...entry, species })}
        onClose={() => setPickerOpen(false)}
      />
    </View>
  );
}

const styles = StyleSheet.create({
  row: {
    flexDirection: "row",
    alignItems: "center",
    gap: 8,
    paddingVertical: 12,
  },

  speciesBtn: {
    flex: 1.2,
    flexDirection: "row",
    alignItems: "center",
    justifyContent: "space-between",
    borderWidth: 1,
    borderColor: colors.border,
    borderRadius: 10,
    paddingHorizontal: 12,
    paddingVertical: 10,
  },

  speciesText: {
    fontSize: 14,
    fontFamily: "Pretendard-SemiBold",
    color: colors.text,
    flexShrink: 1,
  },

  countBox: {
    flex: 1,
    flexDirection: "row",
    alignItems: "center",
    justifyContent: "space-between",
    borderWidth: 1,
    borderColor: colors.border,
    borderRadius: 10,
    paddingHorizontal: 12,
    paddingVertical: 10,
  },

  countInput: {
    flex: 1,
    fontSize: 14,
    fontFamily: "Pretendard-SemiBold",
    color: colors.text,
    padding: 0,
  },

  countUnit: {
    fontSize: 12,
    color: colors.textMuted,
  },

  removeBtn: {
    width: 32,
    height: 32,
    alignItems: "center",
    justifyContent: "center",
  },
});
