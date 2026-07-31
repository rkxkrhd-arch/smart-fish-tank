import { useEffect, useRef, useState } from "react";
import mqtt, { MqttClient } from "mqtt";

import { AmmoniaLevel } from "@/constants/telemetry-status";

export type WaterLevelPayload = {
  tankNormal: boolean;
  tankAbnormal: boolean;
  freshwaterAvailable: boolean;
};

export type TelemetryPayload = {
  sequence: number;
  measuredAt: string;
  temperature: number;
  ph: number;
  waterLevel: WaterLevelPayload;
  ammonia: AmmoniaLevel;
};

const MQTT_URL = process.env.EXPO_PUBLIC_MQTT_WS_URL;
const MQTT_USERNAME = process.env.EXPO_PUBLIC_MQTT_USERNAME;
const MQTT_PASSWORD = process.env.EXPO_PUBLIC_MQTT_PASSWORD;
const TELEMETRY_TOPIC = "smartfishtank/e205/telemetry";

export function useTelemetry() {
  const [connected, setConnected] = useState(false);
  const [data, setData] = useState<TelemetryPayload | null>(null);
  const clientRef = useRef<MqttClient | null>(null);

  useEffect(() => {
    if (!MQTT_URL) {
      console.warn(
        "EXPO_PUBLIC_MQTT_WS_URL이 설정되지 않아 MQTT 연결을 건너뜁니다.",
      );
      return;
    }

    const client = mqtt.connect(MQTT_URL, {
      username: MQTT_USERNAME,
      password: MQTT_PASSWORD,
      reconnectPeriod: 2000,
    });
    clientRef.current = client;

    client.on("connect", () => {
      console.log("[MQTT] 연결 성공, 구독 시도:", TELEMETRY_TOPIC);
      setConnected(true);
      client.subscribe(TELEMETRY_TOPIC, { qos: 0 }, (err, granted) => {
        if (err) {
          console.warn("[MQTT] 구독 실패:", err.message);
        } else {
          console.log("[MQTT] 구독 결과(SUBACK):", granted);
        }
      });
    });

    client.on("close", () => {
      console.log("[MQTT] 연결 종료");
      setConnected(false);
    });

    client.on("error", (err) => {
      console.warn("MQTT 연결 에러:", err.message);
    });

    client.on("reconnect", () => {
      console.log("[MQTT] 재연결 시도");
    });

    client.on("offline", () => {
      console.log("[MQTT] offline 상태 (서버와 통신 불가로 판단됨)");
    });

    client.on("end", () => {
      console.log("[MQTT] 클라이언트 종료(end)");
    });

    client.on("packetreceive", (packet) => {
      console.log("[MQTT] 패킷 수신:", packet.cmd);
    });

    client.on("message", (_topic, payload) => {
      try {
        const parsed: TelemetryPayload = JSON.parse(payload.toString());
        console.log("[MQTT] 메시지 수신:", parsed);
        setData(parsed);
      } catch (err) {
        console.warn("MQTT 페이로드 파싱 실패:", err);
      }
    });

    return () => {
      client.end(true);
      clientRef.current = null;
    };
  }, []);

  return { connected, data };
}
