# Smart Fish Tank — 모바일 앱

해수어항 IoT 모니터링 앱. 수질(수온·pH·암모니아·염분) 실시간 확인, 카메라 스트리밍, 장치 자동 제어 상태 확인, AI 행동 분석 알림을 제공한다.

## 기술 스택

- **Expo** (~54) + **expo-router** (~6) — 파일 기반 라우팅
- **React Native** 0.81 / **React** 19 / **TypeScript**
- **Firebase Cloud Messaging** (`@react-native-firebase`) — 푸시 알림
- **MQTT** (`mqtt`) — 센서 실시간 스트림 구독
- **react-native-gifted-charts** — 그래프 화면 차트

## 화면 구성

### 온보딩

<table>
<tr>
<td align="center"><img src="./docs/스플래시.png" width="160"/><br/>스플래시</td>
<td align="center"><img src="./docs/최초%20가입.png" width="160"/><br/>최초 가입</td>
</tr>
</table>

| 화면 | 경로 | 설명 |
|---|---|---|
| 스플래시 | `app/splash.tsx` | 앱 로고 + 이름 노출 후 자동으로 가입 화면으로 이동 |
| 최초 가입 | `app/onboarding.tsx` | 염도·수조 용량 입력, 사육 어종 선택, 어종별 마리 수 설정 |

### 메인 탭 (`app/(tabs)/`)

<table>
<tr>
<td align="center"><img src="./docs/홈.png" width="160"/><br/>홈</td>
<td align="center"><img src="./docs/그래프%20-%20수온.png" width="160"/><br/>그래프</td>
<td align="center"><img src="./docs/더보기.png" width="160"/><br/>더보기</td>
</tr>
</table>

| 화면 | 경로 | 설명 |
|---|---|---|
| 홈 | `(tabs)/index.tsx` | 카메라 스트리밍, 수질 카드(수온/pH/암모니아/염분), 장치 자동 제어 상태 |
| 그래프 | `(tabs)/graph.tsx` | 수온·pH·암모니아·활동량 추이 차트 |
| 더보기 | `(tabs)/more.tsx` | 내 어항 정보 요약 + 메뉴(알림 설정/자동 제어 설정/합사 정보) 진입점 |

**그래프 지표별 화면**

<table>
<tr>
<td align="center"><img src="./docs/그래프%20-%20수온.png" width="160"/><br/>수온</td>
<td align="center"><img src="./docs/그래프%20-%20pH.png" width="160"/><br/>pH</td>
<td align="center"><img src="./docs/그래프%20-%20암모니아.png" width="160"/><br/>암모니아</td>
<td align="center"><img src="./docs/그래프%20-%20활동량.png" width="160"/><br/>활동량</td>
</tr>
</table>

### 더보기 하위 화면

<table>
<tr>
<td align="center"><img src="./docs/내%20어항%20정보.png" width="160"/><br/>내 어항 정보</td>
<td align="center"><img src="./docs/알림%20설정.png" width="160"/><br/>알림 설정</td>
<td align="center"><img src="./docs/자동%20제어%20설정.png" width="160"/><br/>자동 제어 설정</td>
<td align="center"><img src="./docs/자동%20제어%20설정%20모달.png" width="160"/><br/>자동 제어 설정 (모달)</td>
<td align="center"><img src="./docs/합사%20정보.png" width="160"/><br/>합사 정보</td>
<td align="center"><img src="./docs/합사%20정보%20결과.png" width="160"/><br/>합사 정보 결과</td>
</tr>
</table>

| 화면 | 경로 | 설명 |
|---|---|---|
| 내 어항 정보 | `app/tank-info.tsx` | 보유 어종/마리 수 편집 |
| 알림 설정 | `app/notification-settings.tsx` | 알림 카테고리별 수신 on/off |
| 자동 제어 설정 | `app/manual-control.tsx` | 히터·펌프·급여기 자동/수동 전환, 염분·급여 시간 설정 |
| 합사 정보 | `app/cohabit.tsx` | 새 어종 합사 가능 여부 진단, 진단 결과 화면 표시 |

### 알림

<table>
<tr>
<td align="center"><img src="./docs/알림%20목록.png" width="160"/><br/>알림 목록</td>
<td align="center"><img src="./docs/활동량%20알림%20상세.png" width="160"/><br/>알림 상세</td>
</tr>
</table>

| 화면 | 경로 | 설명 |
|---|---|---|
| 알림 목록 | `app/notifications.tsx` | 카테고리별 필터, 탭하면 읽음 처리 |
| 알림 상세 | `app/notifications/[id].tsx` | AI 행동 분석 알림만 진입 — 현재값/평소값 비교, AI 분석 요약, 권장 조치 |

## 폴더 구조

```
mobile/
├── app/                          expo-router 라우트 (파일 = 화면)
│   ├── (tabs)/                   하단 탭 3개 — 홈 · 그래프 · 더보기
│   │   ├── index.tsx             홈
│   │   ├── graph.tsx             그래프
│   │   └── more.tsx              더보기
│   ├── notifications/
│   │   └── [id].tsx              알림 상세
│   ├── splash.tsx                스플래시
│   ├── onboarding.tsx            최초 가입
│   ├── tank-info.tsx             내 어항 정보
│   ├── notification-settings.tsx 알림 설정
│   ├── manual-control.tsx        자동 제어 설정
│   ├── cohabit.tsx               합사 정보
│   └── _layout.tsx               루트 스택 · 폰트 로드 · 시작 화면(splash) 지정
│
├── components/                   화면별 하위 컴포넌트
│   ├── cohabit/
│   ├── graph/
│   ├── manual-control/
│   ├── more/
│   ├── notifications/
│   ├── tank-info/
│   └── *.tsx                     공통 컴포넌트 (header, water-card, camera-feed 등)
│
├── constants/                    목업 데이터 + 테마
│   └── theme.tsx                 색상 · 타이포 등 디자인 토큰
│                                  (백엔드 미연동 화면은 이 폴더에서 값을 가져옴)
│
├── store/                        화면 간 공유 상태
│   └── notifications-store.ts    알림 읽음 여부 → 헤더 뱃지 카운트
│
└── docs/                         README용 스크린샷
```

## 시작하기

```bash
npm install
cp .env.example .env      # 값 채우기
npm start                 # Expo Go로 QR 스캔해서 실행
```

**Expo Go로 안 되는 것**: 푸시 알림(FCM)은 Expo Go에서 Android 수신이 불가능하다 — 아래 "푸시 알림 개발 빌드" 참고.

### 환경 변수

| 변수 | 용도 |
|---|---|
| `EXPO_PUBLIC_CAMERA_STREAM_URL` | 홈 화면 카메라 스트리밍 주소 |
| `EXPO_PUBLIC_MQTT_WS_URL` | 센서 값 실시간 구독용 MQTT WebSocket 주소 |
| `EXPO_PUBLIC_MQTT_USERNAME` / `EXPO_PUBLIC_MQTT_PASSWORD` | MQTT 인증 |

## 푸시 알림(FCM) 개발 빌드

Expo Go는 네이티브 모듈(Firebase Messaging)을 포함하지 않아 Android 푸시를 받을 수 없다. 아래 순서로 development build를 만들어야 한다.

```bash
npx expo prebuild --platform android   # android/ 네이티브 프로젝트 생성 (최초 1회 또는 네이티브 설정 변경 시)
npx expo run:android                   # 연결된 실기기/에뮬레이터에 빌드 후 설치
```

- `android/`, `ios/`는 `.gitignore` 대상이라 각자 로컬에서 생성해야 한다.
- 빌드에는 로컬 Android SDK + JDK가 필요하다 (`JAVA_HOME` 환경변수 설정 필요).
- 이후 JS/TS 코드만 수정하는 경우 재빌드 없이 Fast Refresh로 반영된다. 재빌드가 필요한 경우: 네이티브 모듈 추가, `app.json`의 네이티브 설정 변경, `google-services.json` 변경.
- `google-services.json`은 비밀 값이 아니라 커밋 대상이다 (앱 빌드 시 어차피 APK에 포함됨). 대신 GCP 콘솔에서 해당 API 키에 애플리케이션 제한(패키지명+SHA-1)이 걸려 있는지 확인할 것.
