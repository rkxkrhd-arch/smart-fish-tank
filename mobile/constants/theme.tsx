// 상태 단계와 색은 constants/alert-stage.ts의 AlertStage / ALERT_STAGE_STYLE로 통일했다.
// 여기 있던 Status(3단계)는 암모니아의 "경고"를 담지 못해 걷어냈다.

export const colors = {
  text: "#000000",
  textMuted: "#8a92a5", // 흐린 보조 글자색 (라벨, 캡션 등)
  border: "#e8eaed", // 카드, 버튼 테두리 기본색
  bg: "#ffffff", // 화면 배경색

  black: "#000000", // 카메라 미리보기 등 순수 검정 배경
  white: "#ffffff", // 어두운 배경 위 흰 글자

  // 장치가 켜져 있을 때 쓰는 초록 계열.
  // 🔴 세 값 모두 ALERT_STAGE_STYLE.NORMAL("정상")과 같은 색이다 — 같은 화면에서
  //    센서 카드의 "정상" 과 자동제어 ON 이 다른 초록이면 두 초록이 다른 뜻처럼 읽힌다.
  //    (alert-stage.ts 의 NORMAL: tint #e0f7e8 · accent #22c55e)
  onTint: "#e0f7e8", // 아이콘 뒤 배경 = NORMAL.tint
  onIcon: "#22c55e", // 아이콘 색 = NORMAL.accent
  onBorder: "#22c55e", // 카드 테두리, 보조 텍스트 색 = NORMAL.accent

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

/**
 * 카드가 배경에서 떠 보이게 하는 그림자.
 *
 * 배경도 흰색이고 카드도 흰색이라(`bg` === 카드 배경) 둘을 가르는 건 1px 테두리
 * 하나뿐이었다. 그래서 화면 전체가 종이에 인쇄한 것처럼 납작했다 — 깊이를 주는 게
 * 이 값들의 일이다.
 *
 * 그림자 색을 순검정이 아니라 남색({@link colors.iconDark})으로 둔다. 흰 바탕에
 * 검정 그림자를 깔면 회색 때가 낀 것처럼 탁해 보이는데, 화면 글자색 쪽으로 살짝
 * 기울이면 같은 진하기에서도 맑게 떨어진다.
 *
 * <h2>🔴 두 가지 함정</h2>
 *
 * **1. iOS — 같은 View 에 `overflow: "hidden"` 을 주면 그림자가 잘린다.**
 * iOS 에서 `overflow: hidden` 은 `masksToBounds` 라, 뷰 **바깥**에 그려지는
 * 그림자까지 같이 잘라낸다. 내용을 둥글게 깎아야 하는 카드(카메라처럼)는 반드시
 * 바깥 뷰에 그림자, 안쪽 뷰에 `overflow: hidden` 으로 **두 겹**으로 나눈다.
 *
 * **2. Android — 배경색이 없는 뷰에는 그림자가 안 나온다.**
 * `elevation` 은 뷰의 불투명한 배경을 기준으로 그림자를 그린다. 테두리만 있고
 * `backgroundColor` 가 없는 칸은 흰 배경 위에서 흰색처럼 보일 뿐 실제로는 투명이라,
 * 그림자가 통째로 사라진다. 그림자를 주는 카드에는 `backgroundColor` 를 함께 둔다.
 */
export const shadows = {
  /** 수질 카드·장치 칸처럼 배경 위에 얹히는 작은 카드. */
  card: {
    shadowColor: colors.iconDark,
    shadowOffset: { width: 0, height: 3 },
    shadowOpacity: 0.1,
    shadowRadius: 10,
    elevation: 3,
  },

  /**
   * 카메라 미리보기처럼 화면에서 한 덩어리를 차지하는 큰 판.
   *
   * 카드보다 확실히 진하다. 같은 세기로 주면 큰 면적에서는 그림자가 묽어져
   * 저 혼자 납작해 보이고, 주변 카드만 떠 있는 어긋난 화면이 된다.
   */
  panel: {
    shadowColor: colors.iconDark,
    shadowOffset: { width: 0, height: 5 },
    shadowOpacity: 0.18,
    shadowRadius: 16,
    elevation: 7,
  },
};
