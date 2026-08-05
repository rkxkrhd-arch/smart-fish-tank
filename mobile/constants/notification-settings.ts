import { Ionicons } from "@expo/vector-icons";

import { NotificationSettings } from "@/lib/api/notification-settings";

/**
 * 알림 설정 화면의 항목 목록.
 *
 * ⚠️ id 는 서버 계약 키다(`NotificationSettings`). 마음대로 바꾸면 저장이 어긋난다.
 *    타입으로 묶어두어 오타가 나면 컴파일이 막히게 한다.
 */
export type NotificationSetting = {
  id: keyof NotificationSettings;
  icon: keyof typeof Ionicons.glyphMap;
  label: string;
};

export const NOTIFICATION_SETTINGS: NotificationSetting[] = [
  { id: "lowWaterRefill", icon: "water-outline", label: "저수위 자동 보충 알림" },
  { id: "temperature", icon: "thermometer-outline", label: "수온 이상 알림" },
  { id: "salinity", icon: "layers-outline", label: "염도 이상 알림" },
  { id: "ph", icon: "flask-outline", label: "pH 이상 알림" },
  { id: "ammonia", icon: "shield-checkmark-outline", label: "암모니아 이상 알림" },
  { id: "feeding", icon: "restaurant-outline", label: "급여 알림" },
  { id: "behavior", icon: "pulse-outline", label: "AI 이상 행동 알림" },
];
