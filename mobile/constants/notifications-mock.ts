import { Ionicons } from "@expo/vector-icons";

export type NotificationCategory =
  | "temperature"
  | "ammonia"
  | "ph"
  | "feed"
  | "ai";

export type NotificationItem = {
  id: string;
  category: NotificationCategory;
  title: string;
  time: string;
  read: boolean;
};

export const NOTIFICATION_CATEGORIES: {
  id: "all" | NotificationCategory;
  label: string;
}[] = [
  { id: "all", label: "전체" },
  { id: "temperature", label: "수온" },
  { id: "ammonia", label: "암모니아" },
  { id: "ph", label: "pH" },
  { id: "feed", label: "급여" },
  { id: "ai", label: "AI 행동 분석" },
];

export const NOTIFICATION_CATEGORY_ICON: Record<
  NotificationCategory,
  keyof typeof Ionicons.glyphMap
> = {
  temperature: "thermometer-outline",
  ammonia: "shield-checkmark-outline",
  ph: "flask-outline",
  feed: "restaurant-outline",
  ai: "pulse-outline",
};

// AI 행동 분석 알림만 LLM 판단이 필요해 상세 화면으로 진입한다. 나머지 카테고리는 목록에서 내용이 끝난다.
export const NOTIFICATION_DETAIL_CATEGORY: NotificationCategory = "ai";

export const NOTIFICATIONS: NotificationItem[] = [
  {
    id: "1",
    category: "temperature",
    title: "수온이 증가하여 위험 단계에 진입하였습니다.",
    time: "오늘 11:47",
    read: false,
  },
  {
    id: "2",
    category: "ammonia",
    title: "암모니아 수치가 0.5ppm으로 상승했습니다.",
    time: "오늘 09:27",
    read: false,
  },
  {
    id: "3",
    category: "ph",
    title: "pH가 7.2로 정상 범위로 복귀했습니다.",
    time: "오늘 08:15",
    read: true,
  },
  {
    id: "4",
    category: "feed",
    title: "예정된 급여가 정상적으로 완료되었습니다.",
    time: "오늘 09:00",
    read: true,
  },
  {
    id: "5",
    category: "ai",
    title: "평소보다 활동량이 40% 감소했습니다.",
    time: "오늘 07:40",
    read: false,
  },
];
