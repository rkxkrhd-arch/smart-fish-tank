import { Ionicons } from "@expo/vector-icons";
import { Tabs } from "expo-router";
import { useSafeAreaInsets } from "react-native-safe-area-context";

import { Text } from "@/components/text";
import { colors } from "@/constants/theme";

export default function TabLayout() {
  const insets = useSafeAreaInsets();

  return (
    <Tabs
      screenOptions={{
        headerShown: false,
        tabBarActiveTintColor: colors.text,
        tabBarInactiveTintColor: colors.textMuted,
        tabBarStyle: {
          borderTopWidth: 1,
          borderTopColor: colors.border,
          backgroundColor: colors.bg,
          height: 56 + Math.max(insets.bottom, 12),
          paddingTop: 8,
          paddingBottom: Math.max(insets.bottom, 12),
        },
      }}
    >
      <Tabs.Screen
        name="index"
        options={{
          title: "홈",
          tabBarIcon: ({ color }) => (
            <Ionicons name="home" size={22} color={color} />
          ),
          tabBarLabel: ({ color, focused }) => (
            <Text
              style={{
                fontSize: 10,
                color,
                fontFamily: focused
                  ? "Pretendard-SemiBold"
                  : "Pretendard-Regular",
              }}
            >
              홈
            </Text>
          ),
        }}
      />
      <Tabs.Screen
        name="graph"
        options={{
          title: "그래프",
          tabBarIcon: ({ color }) => (
            <Ionicons name="bar-chart-outline" size={22} color={color} />
          ),
          tabBarLabel: ({ color, focused }) => (
            <Text
              style={{
                fontSize: 10,
                color,
                fontFamily: focused
                  ? "Pretendard-SemiBold"
                  : "Pretendard-Regular",
              }}
            >
              그래프
            </Text>
          ),
        }}
      />
      <Tabs.Screen
        name="more"
        options={{
          title: "더보기",
          tabBarIcon: ({ color }) => (
            <Ionicons name="ellipsis-horizontal" size={22} color={color} />
          ),
          tabBarLabel: ({ color, focused }) => (
            <Text
              style={{
                fontSize: 10,
                color,
                fontFamily: focused
                  ? "Pretendard-SemiBold"
                  : "Pretendard-Regular",
              }}
            >
              더보기
            </Text>
          ),
        }}
      />
    </Tabs>
  );
}
