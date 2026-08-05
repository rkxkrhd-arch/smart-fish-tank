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

/**
 * 🔴 **수위 항목이 없다** (S15P11E205-271 · 사용자 결정 2026-08-05).
 *
 * 예전에는 `lowWaterRefill`("저수위 자동 보충 알림")이 맨 위에 있었고, 그 토글 하나가
 * 어항 수위와 보충통 잔량 두 센서를 덮었다(백엔드 `PushType.WATER_LEVEL`).
 *
 * <h2>왜 뺐나</h2>
 *
 * 수위와 염도는 **같은 사건의 원인과 결과**다. 염도가 수위에서 역산한 파생값이라
 * 두 등급이 정의상 함께 움직이고, 그래서 물이 한 번 줄 때마다 알림이 두 개 왔다.
 * 사용자에게는 같은 말을 두 번 하는 것이다.
 *
 * 둘 중 **염도를 남겼다** — 조치를 정하는 근거가 농도이고, 수위는 그 농도가 왜 올랐는지를
 * 설명하는 중간 단계다. 저수위 자동 보충은 펌웨어가 알아서 돌리는 동작이라 알릴 사건이 아니다.
 *
 * <h2>⚠️ 계약 키는 남아 있다</h2>
 *
 * `NotificationSettings.lowWaterRefill` 은 그대로다 — PUT 이 전체 교체라 키를 빼면
 * 서버가 400 을 준다. 화면에서만 안 보이고, 켜도 나갈 알림이 없다
 * (백엔드 `AlertPipeline.notifiable` 이 수위 판정을 알림으로 만들지 않는다).
 * 계약에서 지우려면 BE·FE 를 같은 배포로 묶어야 한다.
 */
export const NOTIFICATION_SETTINGS: NotificationSetting[] = [
  { id: "temperature", icon: "thermometer-outline", label: "수온 이상 알림" },
  { id: "salinity", icon: "layers-outline", label: "염도 이상 알림" },
  { id: "ph", icon: "flask-outline", label: "pH 이상 알림" },
  { id: "ammonia", icon: "shield-checkmark-outline", label: "암모니아 이상 알림" },
  { id: "feeding", icon: "restaurant-outline", label: "급여 알림" },
  { id: "behavior", icon: "pulse-outline", label: "AI 이상 행동 알림" },
];
