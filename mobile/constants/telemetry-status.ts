import { colors, Status, STATUS_STYLE } from "@/constants/theme";

export type AmmoniaLevel = "SAFE" | "ALERT" | "ALARM" | "TOXIC";

export function getTempStatus(value: number): Status {
  if (value >= 24 && value <= 26.5) return "normal";
  if (value >= 23 && value <= 27.5) return "warning";
  return "danger";
}

export function getPhStatus(value: number): Status {
  if (value >= 7.8 && value <= 8.4) return "normal";
  if (value >= 7.6 && value <= 8.6) return "warning";
  return "danger";
}

export function getAmmoniaStatus(level: AmmoniaLevel): Status {
  if (level === "SAFE") return "normal";
  if (level === "ALERT") return "warning";
  return "danger";
}

export function statusIconStyle(status: Status): { iconBg: string; iconColor: string } {
  if (status === "normal") {
    return { iconBg: colors.onTint, iconColor: colors.onIcon };
  }
  return {
    iconBg: STATUS_STYLE[status].badgeBg,
    iconColor: STATUS_STYLE[status].badgeText,
  };
}
