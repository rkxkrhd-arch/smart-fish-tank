import { Ionicons } from "@expo/vector-icons";
import { useRouter } from "expo-router";
import { useEffect, useState } from "react";
import {
  ActivityIndicator,
  Alert as RNAlert,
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
import {
  createLivestock,
  deleteLivestock,
  updateLivestock,
} from "@/lib/api/livestock";
import { getMyTankId, getUserId } from "@/lib/storage";

// 새로 추가한 줄에 붙일 임시 id. 서버에 저장되기 전까지만 쓴다.
let nextId = 1;

export default function TankInfoScreen() {
  const router = useRouter();
  const insets = useSafeAreaInsets();
  const { items, loading, failed, reload } = useLivestock();

  // 서버 값을 받아 편집용 상태로 옮긴다.
  const [entries, setEntries] = useState<FishEntry[]>([]);

  // 저장이 도는 동안 버튼을 잠근다. 연타로 같은 생물이 두 번 등록되는 것을 막는다.
  const [saving, setSaving] = useState(false);

  useEffect(() => {
    if (!items) return;
    setEntries(
      items.map((item) => ({
        id: String(item.livestockId),
        speciesId: item.speciesId,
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
      { id: `new-${nextId++}`, speciesId: null, species: "", count: 1 },
    ]);
  }

  function handleChange(id: string, next: FishEntry) {
    setEntries((prev) => prev.map((e) => (e.id === id ? next : e)));
  }

  function handleRemove(id: string) {
    setEntries((prev) => prev.filter((e) => e.id !== id));
  }

  /**
   * 저장. 서버 목록(items)과 화면 상태(entries)를 비교해 <b>바뀐 것만</b> 보낸다.
   *
   * 전부 지우고 다시 넣는 방식은 쓰지 않는다 — livestockId 가 매번 바뀌어
   * 나중에 이 id 를 참조하는 곳(합사 정보 등)이 생기면 조용히 끊어진다.
   *
   * 🔴 어종 변경은 PATCH 로 못 한다. 서버 `LivestockUpdateRequest` 에 speciesId 가 없다 —
   *    "다른 종으로 바꾸는 것" 은 삭제 후 등록이라는 것이 서버 쪽 판단이다(그 DTO 주석).
   *    그래서 같은 줄이라도 종이 달라졌으면 DELETE → POST 로 처리한다.
   */
  async function handleSave() {
    if (saving) return;

    const [userId, tankId] = await Promise.all([getUserId(), getMyTankId()]);
    if (userId === null || tankId === null) {
      RNAlert.alert("저장", "어항 정보를 찾지 못했어요. 앱을 다시 시작해주세요.");
      return;
    }

    // 어종을 안 고른 줄은 그냥 건너뛰지 않는다. 건너뛰면 사용자는 저장됐다고 믿는데
    // 그 줄만 조용히 사라진다 — 실패를 성공처럼 보이게 하는 가장 나쁜 조합이다.
    if (entries.some((e) => e.speciesId === null)) {
      RNAlert.alert("저장", "어종을 선택하지 않은 줄이 있어요.");
      return;
    }

    // 서버가 @Min(1) 로 막고 400 을 준다. 여기서 걸러야 사용자가 읽을 수 있는 말로 나간다.
    if (entries.some((e) => e.count < 1)) {
      RNAlert.alert("저장", "마리수는 1 이상이어야 해요.");
      return;
    }

    const before = items ?? [];
    const tasks: Promise<boolean>[] = [];

    // ① 화면에서 사라진 줄 → 삭제
    for (const item of before) {
      const stillThere = entries.some((e) => e.id === String(item.livestockId));
      if (!stillThere) {
        tasks.push(deleteLivestock(userId, tankId, item.livestockId));
      }
    }

    for (const entry of entries) {
      // 위에서 null 을 걸렀지만 타입을 좁히려면 여기서 한 번 더 잡아야 한다.
      const speciesId = entry.speciesId;
      if (speciesId === null) continue;

      const origin = before.find((i) => String(i.livestockId) === entry.id);

      // ② 새로 추가한 줄 → 등록
      if (!origin) {
        tasks.push(createLivestock(userId, tankId, speciesId, entry.count));
        continue;
      }

      // ③ 어종이 바뀐 줄 → 삭제 후 등록
      //    삭제가 실패하면 등록하지 않는다. 둘 다 나가면 같은 종이 두 줄이 된다.
      if (origin.speciesId !== speciesId) {
        tasks.push(
          deleteLivestock(userId, tankId, origin.livestockId).then((ok) =>
            ok ? createLivestock(userId, tankId, speciesId, entry.count) : false,
          ),
        );
        continue;
      }

      // ④ 마리수만 바뀐 줄 → 수정
      if (origin.quantity !== entry.count) {
        tasks.push(updateLivestock(userId, tankId, origin.livestockId, entry.count));
      }
    }

    // 바뀐 게 없으면 요청도 없다. 누를 때마다 서버를 두드릴 이유가 없다.
    if (tasks.length === 0) {
      router.back();
      return;
    }

    setSaving(true);
    try {
      const results = await Promise.all(tasks);

      // 일부만 실패해도 나머지는 이미 서버에 반영됐다. 목록을 다시 받아 화면과 서버를
      // 맞춘 뒤에 알린다 — 안 그러면 "실패" 라고 띄운 화면이 옛 값을 보여준다.
      await reload();

      if (results.some((ok) => !ok)) {
        RNAlert.alert(
          "저장",
          "일부 항목을 저장하지 못했어요. 목록을 다시 확인해주세요.",
        );
        return;
      }

      router.back();
    } finally {
      setSaving(false);
    }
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

      <TouchableOpacity
        style={[styles.saveBtn, saving && styles.saveBtnOff]}
        activeOpacity={0.8}
        disabled={saving}
        onPress={handleSave}
      >
        {saving ? (
          <ActivityIndicator color={colors.white} />
        ) : (
          <Text style={styles.saveBtnText}>저장</Text>
        )}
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

  saveBtnOff: {
    opacity: 0.5,
  },

  saveBtnText: {
    fontSize: 15,
    fontFamily: "Pretendard-Bold",
    color: colors.white,
  },
});
