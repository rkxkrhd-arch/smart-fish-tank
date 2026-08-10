import { Ionicons } from "@expo/vector-icons";
import * as Notifications from "expo-notifications";
import { useFocusEffect, useRouter } from "expo-router";
import { useCallback, useEffect, useRef, useState } from "react";
import {
  ActivityIndicator,
  // 🔴 우리 알림 한 건의 타입 이름도 Alert 다. 그대로 쓰면 조용히 가려진다.
  Alert as RNAlert,
  AppState,
  ScrollView,
  StyleSheet,
  TouchableOpacity,
  View,
} from "react-native";
import { useSafeAreaInsets } from "react-native-safe-area-context";

import { NotificationCategoryTabs } from "@/components/notifications/category-tabs";
import { NotificationCard } from "@/components/notifications/notification-card";
import { Text } from "@/components/text";
import { colors } from "@/constants/theme";
import {
  ALERT_FILTER_TYPES,
  ALERT_TYPE_LABEL,
  AlertType,
} from "@/constants/alert-stage";
import {
  Alert,
  AlertActionResult,
  deleteAlert,
  deleteAllAlerts,
  getAlerts,
  getUnreadCount,
  markAlertRead,
  markAllAlertsRead,
} from "@/lib/api/alerts";
import { getSensorTankId, getUserId } from "@/lib/storage";

const TABS = [
  { id: "all" as const, label: "전체" },
  ...ALERT_FILTER_TYPES.map((type) => ({
    id: type,
    label: ALERT_TYPE_LABEL[type],
  })),
];

type CategoryFilter = (typeof TABS)[number]["id"];

type Session = { userId: number; tankId: number };

/**
 * 탭 → 서버 `type` 파라미터.
 *
 * "전체" 는 `undefined` 다. 파라미터를 아예 붙이지 않아야 서버가 전체로 본다.
 * 나머지 탭 값은 서버가 목록 응답에 실어 보낸 어휘 그대로라 왕복이 성립한다.
 */
function typeOf(category: CategoryFilter): AlertType | undefined {
  return category === "all" ? undefined : category;
}

export default function NotificationsScreen() {
  const router = useRouter();
  const insets = useSafeAreaInsets();

  const [alerts, setAlerts] = useState<Alert[] | null>(null);
  const [failed, setFailed] = useState(false);
  const [category, setCategory] = useState<CategoryFilter>("all");

  // 알림함 조작이 도는 동안 버튼을 잠근다. 연타로 두 번 지우는 것을 막는다.
  const [busy, setBusy] = useState(false);

  /**
   * 지금 탭의 안 읽은 개수. "전체 읽음" 버튼을 잠글지 판단하는 데만 쓴다.
   *
   * 🔴 `alerts` 로 판단하면 안 된다. 목록은 page 0 의 20건뿐인데(무한스크롤 없음)
   *    전체 읽음은 서버에서 그 탭 <b>전부</b>를 처리한다. 화면 20건이 모두 읽음이어도
   *    뒤에 안 읽은 건이 남아 있을 수 있어, 화면만 보고 잠그면 할 일이 있는데 못 누른다.
   *
   * `null` 은 <b>조회 실패</b>다. 0 과 구별한다 — 실패로 잠긴 버튼은 사용자에게
   * "이미 다 읽음" 과 똑같이 보인다.
   */
  const [unread, setUnread] = useState<number | null>(null);

  // 언마운트 뒤 setState 를 막는다. 리스너가 화면보다 오래 살 수 있다.
  const alive = useRef(true);

  /**
   * 목록을 받아온다. 탭이 바뀌면 이 함수의 정체성이 바뀌어 useFocusEffect 가 다시 돈다 —
   * 탭 전환용 effect 를 따로 두지 않는 이유다.
   */
  const load = useCallback(async () => {
    const [userId, tankId] = await Promise.all([
      getUserId(),
      getSensorTankId(),
    ]);

    if (userId === null || tankId === null) {
      if (alive.current) setFailed(true);
      return;
    }

    // 목록과 개수를 같은 탭 기준으로 함께 받는다. 따로 부르면 그 사이에 읽음 처리가
    // 끼어들어 "목록은 다 읽음인데 버튼은 살아있는" 어긋난 조합이 잠깐 보인다.
    const [result, unreadCount] = await Promise.all([
      getAlerts(userId, tankId, typeOf(category)),
      getUnreadCount(userId, tankId, typeOf(category)),
    ]);
    if (!alive.current) return;

    setUnread(unreadCount);

    if (result.ok) {
      setAlerts(result.page.content);
      setFailed(false);
    } else {
      setFailed(true);
    }
  }, [category]);

  // 화면에 들어올 때마다 다시 받는다. 푸시를 탭해서 들어오는 경로가 있어
  // 목록이 오래된 채로 남으면 안 된다.
  useFocusEffect(
    useCallback(() => {
      alive.current = true;
      load();

      return () => {
        alive.current = false;
      };
    }, [load]),
  );

  /**
   * 이 화면을 보고 있는 동안 도착한 알림도 목록에 넣는다.
   *
   * 화면 포커스만 보면 알림 화면을 열어둔 채로는 새 알림이 영영 안 보인다 —
   * 배너는 떴는데 바로 아래 목록에는 없는 상태가 되고, 사용자는 둘 중 무엇을
   * 믿어야 할지 알 수 없다. 홈 배지가 같은 이유로 같은 처리를 한다
   * (hooks/use-unread-count.ts).
   *
   * 🔴 앱 재개(AppState)를 화면 포커스가 대신하지 못한다. 백그라운드에서 알림을
   * 받고 앱으로 돌아와도 네비게이션 포커스는 바뀌지 않아 useFocusEffect 가 돌지 않는다.
   *
   * useFocusEffect 가 아니라 useEffect 에 두는 이유는 등록·해제가 잦으면
   * 그 사이에 도착한 알림을 놓치기 때문이다.
   */
  useEffect(() => {
    const received = Notifications.addNotificationReceivedListener(() => {
      alive.current = true;
      load();
    });

    const appState = AppState.addEventListener("change", (state) => {
      if (state === "active") {
        alive.current = true;
        load();
      }
    });

    return () => {
      received.remove();
      appState.remove();
    };
  }, [load]);

  const items = alerts ?? [];
  const scopeLabel = category === "all" ? "전체" : ALERT_TYPE_LABEL[category];

  // 빈 목록에서 누를 수 있으면 "지웠는데 아무 일도 없는" 것처럼 보인다.
  const actionsDisabled = busy || items.length === 0;

  // 전체 읽음만 조건이 하나 더 있다 — 이미 다 읽었으면 눌러도 바뀌는 게 없다.
  // 조회에 실패했을 때(null)는 잠그지 않는다. 위 unread 주석 참고.
  const readAllDisabled = actionsDisabled || unread === 0;

  const changeCategory = (next: CategoryFilter) => {
    if (next === category) return;

    setCategory(next);

    // 이전 탭 목록을 남겨두면 새 탭의 결과인 것처럼 잠깐 보인다.
    // 그 상태에서 "전체 삭제" 를 누르면 화면과 다른 집합이 지워진다.
    setAlerts(null);
    setFailed(false);
  };

  const getSession = async (): Promise<Session | null> => {
    const [userId, tankId] = await Promise.all([
      getUserId(),
      getSensorTankId(),
    ]);

    return userId === null || tankId === null ? null : { userId, tankId };
  };

  /**
   * 알림함 조작 3종의 공통 뼈대.
   *
   * 응답 `count` 로 화면을 직접 고치지 않고 목록을 다시 받는다. count 는 "처리 건수" 라
   * 화면 상태와 1:1 로 대응하지 않는다 — 이미 읽은 알림을 지워도 1 이다.
   * 서버가 정본이므로 다시 받는 편이 계산해서 맞추는 것보다 어긋날 여지가 없다.
   */
  const run = async (
    label: string,
    action: (session: Session) => Promise<AlertActionResult>,
  ) => {
    const session = await getSession();
    if (!session) return;

    setBusy(true);
    try {
      const result = await action(session);

      if (!result.ok) {
        RNAlert.alert(label, "처리하지 못했어요. 잠시 후 다시 시도해주세요.");
        return;
      }

      await load();
    } finally {
      // alive 로 막지 않는다. 화면을 벗어났다 돌아왔을 때 busy 가 true 로 남으면
      // 버튼이 영영 잠긴다.
      setBusy(false);
    }
  };

  const handleReadAll = () =>
    run("전체 읽음", (s) =>
      markAllAlertsRead(s.userId, s.tankId, typeOf(category)),
    );

  /**
   * 전체 삭제만 되묻는다.
   *
   * 되돌릴 수 없고 범위가 넓다. 개별 삭제는 대상이 눈앞의 한 건이라 되묻지 않는다 —
   * 매번 확인창이 뜨면 정리하는 동작 자체가 번거로워진다.
   */
  const handleDeleteAll = () => {
    RNAlert.alert(
      "전체 삭제",
      `${scopeLabel} 알림을 삭제할까요? 되돌릴 수 없습니다.`,
      [
        { text: "취소", style: "cancel" },
        {
          text: "삭제",
          style: "destructive",
          onPress: () =>
            run("전체 삭제", (s) =>
              deleteAllAlerts(s.userId, s.tankId, typeOf(category)),
            ),
        },
      ],
    );
  };

  const handleDelete = (item: Alert) =>
    run("삭제", (s) => deleteAlert(s.userId, item.alertId));

  /**
   * 읽음 처리는 서버 응답을 기다리지 않는다.
   * 화면을 먼저 바꾸고 요청을 보낸다 — 실패해도 다음 조회에서 맞춰진다.
   *
   * 🔴 **어디로도 보내지 않는다.** 예전에는 `BEHAVIOR` 만 상세 화면으로 넘겼지만
   *    그 화면은 지웠다(S15P11E205-284). 카드를 누르는 것은 읽음 처리가 전부다.
   */
  const handlePress = async (item: Alert) => {
    if (!item.read) {
      setAlerts((prev) =>
        (prev ?? []).map((a) =>
          a.alertId === item.alertId ? { ...a, read: true } : a,
        ),
      );

      const userId = await getUserId();
      if (userId !== null) markAlertRead(userId, item.alertId);
    }
  };

  return (
    // 헤더·탭·액션은 고정이고 카드 목록만 스크롤한다.
    // 화면 전체를 스크롤하면 알림이 많을 때 탭과 "전체 삭제" 가 위로 밀려 사라져,
    // 지금 어느 탭을 지우는 것인지 못 본 채 버튼을 찾아 되돌아가게 된다.
    <View style={[styles.screen, { paddingTop: insets.top + 16 }]}>
      <View style={styles.header}>
        <TouchableOpacity
          style={styles.backBtn}
          activeOpacity={0.7}
          onPress={() => router.back()}
        >
          <Ionicons name="arrow-back" size={20} color={colors.iconDark} />
        </TouchableOpacity>
        <Text style={styles.title}>알림</Text>
      </View>

      <NotificationCategoryTabs<CategoryFilter>
        tabs={TABS}
        active={category}
        onChange={changeCategory}
      />

      <View style={styles.actions}>
        <View style={styles.actionBtns}>
          <TouchableOpacity
            style={[styles.actionBtn, readAllDisabled && styles.actionBtnOff]}
            activeOpacity={0.7}
            disabled={readAllDisabled}
            onPress={handleReadAll}
          >
            <Text style={styles.actionText}>전체 읽음</Text>
          </TouchableOpacity>

          <TouchableOpacity
            style={[styles.actionBtn, actionsDisabled && styles.actionBtnOff]}
            activeOpacity={0.7}
            disabled={actionsDisabled}
            onPress={handleDeleteAll}
          >
            <Text style={[styles.actionText, styles.actionTextDanger]}>
              전체 삭제
            </Text>
          </TouchableOpacity>
        </View>
      </View>

      <ScrollView
        style={styles.list}
        // 하단 인셋을 더한다. 안 더하면 마지막 카드가 시스템 내비게이션 바 뒤에
        // 깔려 끝까지 내려도 잘린 채로 남는다.
        contentContainerStyle={[
          styles.listContent,
          { paddingBottom: insets.bottom + 24 },
        ]}
        showsVerticalScrollIndicator={false}
      >
        {alerts === null && !failed ? (
          <ActivityIndicator style={styles.state} color={colors.textMuted} />
        ) : failed ? (
          <Text style={styles.empty}>알림을 불러오지 못했어요.</Text>
        ) : items.length === 0 ? (
          <Text style={styles.empty}>해당하는 알림이 없습니다.</Text>
        ) : (
          items.map((item) => (
            <NotificationCard
              key={item.alertId}
              item={item}
              onPress={() => handlePress(item)}
              onDelete={() => handleDelete(item)}
            />
          ))
        )}
      </ScrollView>
    </View>
  );
}

const styles = StyleSheet.create({
  screen: {
    flex: 1,
    backgroundColor: colors.bg,
    paddingHorizontal: 16,
  },

  list: {
    flex: 1,
    // 목록이 화면 밖으로 넘칠 때 고정 영역 아래에서만 움직이도록 잘라낸다.
    // 이게 없으면 카드가 위로 지나가며 탭·버튼과 겹쳐 보인다.
    overflow: "hidden",
  },

  listContent: {
    // paddingBottom 은 안전 영역을 더해 화면에서 넣는다.
    paddingTop: 2,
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

  actions: {
    flexDirection: "row",
    alignItems: "center",
    justifyContent: "flex-end",
    gap: 8,
    marginBottom: 12,
  },

  actionBtns: {
    flexDirection: "row",
    gap: 8,
  },

  actionBtn: {
    paddingHorizontal: 10,
    paddingVertical: 6,
    borderRadius: 10,
    borderWidth: 1,
    borderColor: colors.border,
  },

  actionBtnOff: {
    opacity: 0.4,
  },

  actionText: {
    fontSize: 11,
    fontFamily: "Pretendard-SemiBold",
    color: colors.iconDark,
  },

  actionTextDanger: {
    color: "#b00c0c",
  },

  state: {
    marginTop: 40,
  },

  empty: {
    textAlign: "center",
    color: colors.textMuted,
    marginTop: 40,
  },
});
