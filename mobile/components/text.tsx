import { Text as RNText, TextProps } from "react-native";

const USE_PRETENDARD = true;

export function Text({ style, ...props }: TextProps) {
  return (
    <RNText
      style={[
        USE_PRETENDARD ? { fontFamily: "Pretendard-Regular" } : null,
        style,
      ]}
      {...props}
    />
  );
}
