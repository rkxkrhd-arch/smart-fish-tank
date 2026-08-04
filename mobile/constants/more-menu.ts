import { Ionicons } from "@expo/vector-icons";

export type MenuItem = {
  id: string;
  label: string;
  icon: keyof typeof Ionicons.glyphMap;
};

export const MORE_MENU: MenuItem[] = [
  { id: "notification", label: "알림 설정", icon: "notifications-outline" },
  { id: "manual", label: "수동 제어", icon: "toggle-outline" },
  { id: "cohabit", label: "합사 정보", icon: "fish-outline" },
];
