import { Ionicons } from "@expo/vector-icons";

export type NotificationSetting = {
  id: string;
  icon: keyof typeof Ionicons.glyphMap;
  label: string;
};

export const NOTIFICATION_SETTINGS: NotificationSetting[] = [
  { id: "lowWaterRefill", icon: "water-outline", label: "저수위 자동 보충 알림" },
  { id: "temperature", icon: "thermometer-outline", label: "수온 이상 알림" },
  { id: "salinity", icon: "layers-outline", label: "염분 이상 알림" },
  { id: "ph", icon: "flask-outline", label: "pH 이상 알림" },
  { id: "ammonia", icon: "shield-checkmark-outline", label: "암모니아 이상 알림" },
  { id: "feed", icon: "restaurant-outline", label: "급여 알림" },
  { id: "ai", icon: "pulse-outline", label: "AI 이상 행동 알림" },
];
