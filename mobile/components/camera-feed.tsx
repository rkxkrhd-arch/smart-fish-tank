import { Ionicons } from "@expo/vector-icons";
import * as ScreenOrientation from "expo-screen-orientation";
import { useFocusEffect } from "expo-router";
import { useCallback, useEffect, useRef, useState } from "react";
import { Modal, Pressable, StyleSheet, View } from "react-native";
import { useSafeAreaInsets } from "react-native-safe-area-context";
import { WebView } from "react-native-webview";

import { Text } from "@/components/text";
import { colors, shadows } from "@/constants/theme";

const CAMERA_BASE_URL = process.env.EXPO_PUBLIC_CAMERA_STREAM_URL;

if (!CAMERA_BASE_URL) {
  throw new Error(
    "EXPO_PUBLIC_CAMERA_STREAM_URL이 .env에 설정되지 않았습니다. .env.example을 참고해 .env를 만들어주세요.",
  );
}

const STREAM_URL = `${CAMERA_BASE_URL}?controls=false`;

const FILL_VIDEO_CSS = `
  (function() {
    function addStyle() {
      const style = document.createElement("style");
      style.innerHTML = "#video { object-fit: cover !important; }";
      document.head.appendChild(style);
    }
    if (document.head) {
      addStyle();
    } else {
      document.addEventListener("DOMContentLoaded", addStyle);
    }
  })();
  true;
`;

function Stream({ webviewRef }: { webviewRef?: React.RefObject<WebView | null> }) {
  return (
    <WebView
      ref={webviewRef}
      source={{ uri: STREAM_URL }}
      style={styles.webview}
      allowsInlineMediaPlayback
      mediaPlaybackRequiresUserAction={false}
      javaScriptEnabled
      domStorageEnabled
      injectedJavaScriptBeforeContentLoaded={FILL_VIDEO_CSS}
      injectedJavaScript={FILL_VIDEO_CSS}
    />
  );
}

export function CameraFeed() {
  const insets = useSafeAreaInsets();
  const [fullscreen, setFullscreen] = useState(false);
  const webviewRef = useRef<WebView>(null);
  const hasFocusedBefore = useRef(false);

  useEffect(() => {
    if (fullscreen) {
      ScreenOrientation.lockAsync(ScreenOrientation.OrientationLock.LANDSCAPE);
    } else {
      ScreenOrientation.lockAsync(
        ScreenOrientation.OrientationLock.PORTRAIT_UP,
      );
    }
  }, [fullscreen]);

  useFocusEffect(
    useCallback(() => {
      if (hasFocusedBefore.current) {
        webviewRef.current?.reload();
      }
      hasFocusedBefore.current = true;
    }, []),
  );

  return (
    <>
      {/* 바깥은 그림자만, 안쪽은 모서리 깎기만 맡는다. 한 뷰에 몰면 iOS 에서
          `overflow: hidden` 이 그림자까지 잘라내 그림자가 사라진다. */}
      <View style={styles.container}>
        <View style={styles.clip}>
          <Stream webviewRef={webviewRef} />

          <View style={styles.liveBadge}>
            <View style={styles.liveDot} />
            <Text style={styles.liveBadgeText}>LIVE</Text>
          </View>

          <Pressable
            style={styles.expandBtn}
            onPress={() => setFullscreen(true)}
            hitSlop={8}
          >
            <Ionicons name="expand-outline" size={16} color={colors.white} />
          </Pressable>
        </View>
      </View>

      <Modal
        visible={fullscreen}
        animationType="fade"
        presentationStyle="fullScreen"
        supportedOrientations={["landscape-left", "landscape-right"]}
        onRequestClose={() => setFullscreen(false)}
      >
        <View style={styles.fullscreenContainer}>
          <Stream />

          <Pressable
            style={[
              styles.closeBtn,
              { top: insets.top + 12, right: insets.right + 16 },
            ]}
            onPress={() => setFullscreen(false)}
            hitSlop={8}
          >
            <Ionicons name="close" size={22} color={colors.white} />
          </Pressable>
        </View>
      </Modal>
    </>
  );
}

const styles = StyleSheet.create({
  // 그림자 담당. 🔴 여기에 `overflow: "hidden"` 을 되돌려 놓지 마라 — iOS 에서
  // 그림자가 잘려 사라진다. 모서리 깎기는 안쪽 `clip` 이 한다.
  container: {
    flex: 1,
    minHeight: 140,
    borderRadius: 16,
    backgroundColor: colors.black,
    marginBottom: 10,
    ...shadows.panel,
  },

  // 모서리 깎기 담당. WebView 는 제 모서리를 스스로 깎지 못해서 부모가 잘라줘야 한다.
  clip: {
    flex: 1,
    borderRadius: 16,
    overflow: "hidden",
  },

  webview: {
    flex: 1,
    backgroundColor: colors.black,
  },

  liveBadge: {
    position: "absolute",
    top: 10,
    left: 10,
    flexDirection: "row",
    alignItems: "center",
    gap: 4,
    backgroundColor: colors.live,
    borderRadius: 16,
    paddingHorizontal: 8,
    paddingVertical: 3,
  },

  liveDot: {
    width: 6,
    height: 6,
    borderRadius: 3,
    backgroundColor: colors.liveDot,
  },

  liveBadgeText: {
    fontSize: 10,
    fontFamily: "Pretendard-Bold",
    color: colors.white,
  },

  expandBtn: {
    position: "absolute",
    top: 10,
    right: 10,
    width: 28,
    height: 28,
    borderRadius: 14,
    alignItems: "center",
    justifyContent: "center",
    backgroundColor: colors.cameraOverlayBtn,
  },

  fullscreenContainer: {
    flex: 1,
    backgroundColor: colors.black,
    justifyContent: "center",
  },

  closeBtn: {
    position: "absolute",
    right: 16,
    width: 36,
    height: 36,
    borderRadius: 18,
    alignItems: "center",
    justifyContent: "center",
    backgroundColor: colors.cameraOverlayBtn,
  },
});
