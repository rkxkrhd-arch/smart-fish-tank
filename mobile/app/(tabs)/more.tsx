import { useRouter } from "expo-router";
import { ScrollView, StyleSheet } from "react-native";
import { useSafeAreaInsets } from "react-native-safe-area-context";

import { Header } from "@/components/header";
import { MenuList } from "@/components/more/menu-list";
import { TankInfoCard } from "@/components/more/tank-info-card";
import { colors } from "@/constants/theme";

export default function MoreScreen() {
  const insets = useSafeAreaInsets();
  const router = useRouter();

  const handleMenuPress = (id: string) => {
    if (id === "notification") {
      router.push("/notification-settings");
    } else if (id === "cohabit") {
      router.push("/cohabit");
    } else if (id === "manual") {
      router.push("/manual-control");
    }
  };

  return (
    <ScrollView
      style={{ backgroundColor: colors.bg }}
      contentContainerStyle={[styles.screen, { paddingTop: insets.top + 16 }]}
    >
      <Header />
      <TankInfoCard onPress={() => router.push("/tank-info")} />
      <MenuList onPress={handleMenuPress} />
    </ScrollView>
  );
}

const styles = StyleSheet.create({
  screen: {
    paddingHorizontal: 16,
    paddingBottom: 32,
  },
});
