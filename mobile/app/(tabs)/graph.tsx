import { StyleSheet, View } from "react-native";

import { Text } from "@/components/text";
import { colors } from "@/constants/theme";

export default function GraphScreen() {
  return (
    <View style={styles.container}>
      <Text style={styles.title}>그래프 화면</Text>
    </View>
  );
}

const styles = StyleSheet.create({
  container: {
    flex: 1,
    alignItems: "center",
    justifyContent: "center",
    backgroundColor: colors.bg,
  },

  title: {
    fontSize: 20,
    fontFamily: "Pretendard-SemiBold",
    color: colors.text,
  },
});
