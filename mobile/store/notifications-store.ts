import { useSyncExternalStore } from "react";

import {
  NOTIFICATIONS as INITIAL_NOTIFICATIONS,
  NotificationItem,
} from "@/constants/notifications-mock";

let notifications: NotificationItem[] = INITIAL_NOTIFICATIONS.map((item) => ({
  ...item,
}));
const listeners = new Set<() => void>();

function emit() {
  listeners.forEach((listener) => listener());
}

function subscribe(listener: () => void) {
  listeners.add(listener);
  return () => listeners.delete(listener);
}

function getSnapshot() {
  return notifications;
}

export function markNotificationRead(id: string) {
  const target = notifications.find((item) => item.id === id);
  if (!target || target.read) return;

  notifications = notifications.map((item) =>
    item.id === id ? { ...item, read: true } : item
  );
  emit();
}

export function useNotifications() {
  return useSyncExternalStore(subscribe, getSnapshot);
}

export function useUnreadNotificationCount() {
  return useNotifications().filter((item) => !item.read).length;
}
