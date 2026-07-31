import { Ionicons } from "@expo/vector-icons";

export type TankStat = { value: string; label: string };
export type MenuItem = {
  id: string;
  label: string;
  icon: keyof typeof Ionicons.glyphMap;
};

export const TANK_STATS: TankStat[] = [
  { value: "14마리", label: "총 마리수" },
  { value: "3종", label: "어종 수" },
];

export const SPECIES_CHIPS: string[] = ["구피", "네온테트라", "베타"];

export const MORE_MENU: MenuItem[] = [
  { id: "notification", label: "알림 설정", icon: "notifications-outline" },
  { id: "manual", label: "수동 제어", icon: "toggle-outline" },
  { id: "cohabit", label: "합사 정보", icon: "fish-outline" },
];
