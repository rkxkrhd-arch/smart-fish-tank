import { Ionicons } from "@expo/vector-icons";
import { useRouter } from "expo-router";
import { useEffect, useState } from "react";
import {
  ActivityIndicator,
  ScrollView,
  StyleSheet,
  TouchableOpacity,
  View,
} from "react-native";
import { useSafeAreaInsets } from "react-native-safe-area-context";

import { FishRow } from "@/components/tank-info/fish-row";
import { Text } from "@/components/text";
import { colors } from "@/constants/theme";
import { FishEntry } from "@/constants/tank-info";
import { useLivestock } from "@/hooks/use-livestock";

// 새로 추가한 줄에 붙일 임시 id. 서버에 저장되기 전까지만 쓴다.
let nextId = 1;

export default function TankInfoScreen() {
  const router = useRouter();
  const insets = useSafeAreaInsets();
  const { items, loading, failed } = useLivestock();

  // 서버 값을 받아 편집용 상태로 옮긴다.
  const [entries, setEntries] = useState<FishEntry[]>([]);

  useEffect(() => {
    if (!items) return;
    setEntries(
      items.map((item) => ({
        id: String(item.livestockId),
        species: item.commonName,
        count: item.quantity,
      })),
    );
  }, [items]);

  const totalCount = entries.reduce((sum, e) => sum + e.count, 0);
  const speciesCount = new Set(entries.map((e) => e.species)).size;

  function handleAdd() {
    setEntries((prev) => [
      ...prev,
      // 어종은 비워두고 사용자가 선택하게 한다. 목록은 모달이 서버에서 받아온다.
      { id: `new-${nextId++}`, species: "", count: 1 },
    ]);
  }

  function handleChange(id: string, next: FishEntry) {
    setEntries((prev) => prev.map((e) => (e.id === id ? next : e)));
  }

  function handleRemove(id: string) {
    setEntries((prev) => prev.filter((e) => e.id !== id));
  }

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
        <Text style={styles.title}>내 어항 정보</Text>
      </View>

      <View style={styles.statRow}>
        <View style={styles.statBox}>
          <Text style={styles.statValue}>{totalCount}마리</Text>
          <Text style={styles.statLabel}>총 마리수</Text>
        </View>
        <View style={styles.statBox}>
          <Text style={styles.statValue}>{speciesCount}종</Text>
          <Text style={styles.statLabel}>어종 수</Text>
        </View>
      </View>

      {loading ? (
        <ActivityIndicator style={styles.state} color={colors.textMuted} />
      ) : failed ? (
        <Text style={styles.state}>어항 정보를 불러오지 못했어요</Text>
      ) : (
        <View style={styles.card}>
          {entries.map((entry, i) => (
            <View key={entry.id}>
              {i > 0 && <View style={styles.divider} />}
              <FishRow
                entry={entry}
                onChange={(next) => handleChange(entry.id, next)}
                onRemove={() => handleRemove(entry.id)}
              />
            </View>
          ))}
        </View>
      )}

      <TouchableOpacity style={styles.addBtn} activeOpacity={0.7} onPress={handleAdd}>
        <Ionicons name="add" size={18} color={colors.menuIconBg} />
        <Text style={styles.addBtnText}>어종 추가</Text>
      </TouchableOpacity>

      <TouchableOpacity style={styles.saveBtn} activeOpacity={0.8} onPress={() => router.back()}>
        <Text style={styles.saveBtnText}>저장</Text>
      </TouchableOpacity>
    </ScrollView>
  );
}

const styles = StyleSheet.create({
  screen: {
    paddingHorizontal: 16,
    paddingBottom: 32,
  },

  state: {
    fontSize: 13,
    fontFamily: "Pretendard-Medium",
    color: colors.textMuted,
    textAlign: "center",
    paddingVertical: 24,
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

  statRow: {
    flexDirection: "row",
    gap: 8,
    marginBottom: 16,
  },

  statBox: {
    flex: 1,
    backgroundColor: colors.tankStatBg,
    borderRadius: 12,
    padding: 12,
    gap: 4,
  },

  statValue: {
    fontSize: 16,
    fontFamily: "Pretendard-Bold",
    color: colors.aiSummaryText,
  },

  statLabel: {
    fontSize: 11,
    color: colors.textMuted,
  },

  card: {
    backgroundColor: colors.bg,
    borderRadius: 16,
    borderWidth: 1,
    borderColor: colors.border,
    paddingHorizontal: 14,
    marginBottom: 12,
  },

  divider: {
    height: 1,
    backgroundColor: colors.border,
  },

  addBtn: {
    flexDirection: "row",
    alignItems: "center",
    justifyContent: "center",
    gap: 6,
    borderWidth: 1,
    borderStyle: "dashed",
    borderColor: colors.menuIconBg,
    borderRadius: 12,
    paddingVertical: 14,
    marginBottom: 24,
  },

  addBtnText: {
    fontSize: 14,
    fontFamily: "Pretendard-SemiBold",
    color: colors.menuIconBg,
  },

  saveBtn: {
    backgroundColor: colors.iconDark,
    borderRadius: 12,
    paddingVertical: 16,
    alignItems: "center",
  },

  saveBtnText: {
    fontSize: 15,
    fontFamily: "Pretendard-Bold",
    color: colors.white,
  },
});
