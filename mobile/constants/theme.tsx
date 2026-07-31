export type Status = "normal" | "warning" | "danger";

export const STATUS_STYLE: Record<
  Status,
  { badgeBg: string; badgeText: string; label: string }
> = {
  normal: { badgeBg: "#e0f7e8", badgeText: "#22c55e", label: "정상" },
  warning: { badgeBg: "#fff0db", badgeText: "#a2610d", label: "주의" },
  danger: { badgeBg: "#ffe7e7", badgeText: "#b00c0c", label: "위험" },
};

export const colors = {
  text: "#000000",
  textMuted: "#8a92a5", // 흐린 보조 글자색 (라벨, 캡션 등)
  border: "#e8eaed", // 카드, 버튼 테두리 기본색
  bg: "#ffffff", // 화면 배경색

  black: "#000000", // 카메라 미리보기 등 순수 검정 배경
  white: "#ffffff", // 어두운 배경 위 흰 글자

  // 장치가 켜져 있을 때 쓰는 초록 계열
  onTint: "#e0f7e8", // 아이콘 뒤 배경
  onIcon: "#22c55e", // 아이콘 색
  onBorder: "#006e25", // 카드 테두리, 보조 텍스트 색

  // 장치가 꺼져 있을 때 쓰는 회색 계열
  offTint: "#f2f2f4",
  offIcon: "#9b9b9c",
  offBorder: "#e1e1e5",

  // LIVE 뱃지(카메라 미리보기) 전용 빨강 계열
  live: "#ff4242",
  liveDot: "#ff7575",

  // 카메라 영상 위에 얹는 아이콘 버튼(확장/닫기)의 반투명 배경
  cameraOverlayBtn: "rgba(0, 0, 0, 0.45)",

  // 짙은 남색 텍스트/아이콘 (헤더 벨 아이콘 등)
  iconDark: "#1a1f2e",

  // 그래프 화면 차트(추이 라인, 막대) 강조색
  chartLine: "#2563eb",

  // 암모니아 4단계 상태 색상 (오름차순 = 위험도 순). onIcon 등 다른 값과
  // 우연히 같아 보이더라도 의미가 다르므로 별도 상수로 관리한다.
  nh3Normal: "#22c55e",
  nh3Caution: "#eab308",
  nh3Warning: "#f97316",
  nh3Danger: "#ef4444",

  // AI 요약 카드 전용 (하늘색 배경 + 남색 계열 텍스트, Figma 기준)
  aiSummaryBg: "#caf0f8",
  aiSummaryText: "#1a1f2e",

  // 더보기 화면 - 메뉴 아이콘 배경 (알림 설정 화면 아이콘도 동일하게 사용)
  menuIconBg: "#00b4d8",
  tankThumbBg: "#d6f3f8", // 보유 어종 칩 배경 (통일)
  tankStatBg: "#f8f9fb", // 통계 박스 배경

  // 최초 가입 화면 전용 (Figma 기준)
  textSubtle: "#6b7280", // 부제목("우리 집 수조 정보를 알려주세요")
  textFaint: "#9ca3af", // 힌트/단위 텍스트, textMuted보다 더 흐린 톤
  inputBg: "#f7f9fb", // 입력창·스테퍼 마이너스 버튼 배경
};
