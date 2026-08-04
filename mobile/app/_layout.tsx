import "../polyfills";

import { useFonts } from "expo-font";
import { Stack } from "expo-router";
import { StatusBar } from "expo-status-bar";
import { useEffect } from "react";
import { SafeAreaProvider } from "react-native-safe-area-context";
import * as ScreenOrientation from "expo-screen-orientation";
import * as SplashScreen from "expo-splash-screen";

import { colors } from "@/constants/theme";
import {
  setupNotificationChannel,
  useNotificationRouting,
} from "@/lib/notification-handler";

SplashScreen.preventAutoHideAsync();

export default function RootLayout() {
  // 알림 탭 처리는 화면과 무관하게 항상 살아있어야 해서 여기에 둔다.
  useNotificationRouting();

  useEffect(() => {
    ScreenOrientation.lockAsync(ScreenOrientation.OrientationLock.PORTRAIT_UP);
    setupNotificationChannel();
  }, []);

  const [loaded] = useFonts({
    "Pretendard-Thin": require("../assets/fonts/Pretendard-Thin.otf"),
    "Pretendard-ExtraLight": require("../assets/fonts/Pretendard-ExtraLight.otf"),
    "Pretendard-Light": require("../assets/fonts/Pretendard-Light.otf"),
    "Pretendard-Regular": require("../assets/fonts/Pretendard-Regular.otf"),
    "Pretendard-Medium": require("../assets/fonts/Pretendard-Medium.otf"),
    "Pretendard-SemiBold": require("../assets/fonts/Pretendard-SemiBold.otf"),
    "Pretendard-Bold": require("../assets/fonts/Pretendard-Bold.otf"),
    "Pretendard-ExtraBold": require("../assets/fonts/Pretendard-ExtraBold.otf"),
    "Pretendard-Black": require("../assets/fonts/Pretendard-Black.otf"),
  });

  // 스플래시는 app/index.tsx가 목적지를 정한 뒤에 내린다.
  // 여기서 폰트만 보고 내리면 판정이 끝나기 전에 빈 화면이 스친다.

  if (!loaded) {
    return null;
  }

  return (
    <SafeAreaProvider>
      <StatusBar style="dark" />
      <Stack
        screenOptions={{
          headerShown: false,
          // 화면이 아직 안 그려진 순간에 기본 검은 배경이 드러나지 않게 한다.
          // 스플래시 배경(app.json)과 같은 흰색이라 전환이 이어져 보인다.
          contentStyle: { backgroundColor: colors.bg },
        }}
      />
    </SafeAreaProvider>
  );
}
