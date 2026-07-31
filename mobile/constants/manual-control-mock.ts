import { Ionicons } from "@expo/vector-icons";

export type DeviceControl = {
  id: string;
  icon: keyof typeof Ionicons.glyphMap;
  label: string;
  momentary?: boolean;
};

export const DEVICE_CONTROLS: DeviceControl[] = [
  { id: "heater", icon: "flame-outline", label: "히터" },
  { id: "fan", icon: "snow-outline", label: "냉각팬" },
  { id: "pump", icon: "sync-outline", label: "에어펌프" },
  { id: "feeder", icon: "restaurant-outline", label: "급여기", momentary: true },
];

export const INITIAL_AUTO_STATE: Record<string, boolean> = {
  heater: true,
  fan: false,
  pump: true,
  feeder: true,
};

export const INITIAL_MANUAL_STATE: Record<string, boolean> = {
  heater: true,
  fan: false,
  pump: true,
};

export const INITIAL_SALINITY = "1.023";
export const INITIAL_FEED_TIME = new Date(2000, 0, 1, 18, 0);
