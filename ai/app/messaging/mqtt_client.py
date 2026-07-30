"""Resilient MQTT publisher for Mosquitto."""

from __future__ import annotations

import logging
import threading
from typing import Any

LOGGER = logging.getLogger(__name__)


class MqttPublisher:
    def __init__(
        self,
        *,
        host: str,
        port: int,
        username: str,
        password: str,
        client_id: str,
        qos: int,
        connect_timeout_seconds: float,
    ) -> None:
        try:
            import paho.mqtt.client as mqtt
        except ImportError as exc:
            raise RuntimeError("paho-mqtt is required for MQTT publishing") from exc

        self._mqtt = mqtt
        self._host = host
        self._port = port
        self._qos = qos
        self._connect_timeout_seconds = connect_timeout_seconds
        self._connected = threading.Event()
        self._started = False

        self._client = mqtt.Client(
            callback_api_version=mqtt.CallbackAPIVersion.VERSION2,
            client_id=client_id,
            protocol=mqtt.MQTTv311,
        )
        self._client.username_pw_set(username, password)
        self._client.reconnect_delay_set(min_delay=1, max_delay=30)
        self._client.max_queued_messages_set(120)
        self._client.on_connect = self._on_connect
        self._client.on_disconnect = self._on_disconnect

    @property
    def connected(self) -> bool:
        return self._connected.is_set()

    def connect(self) -> None:
        if self._started:
            return
        self._client.connect_async(self._host, self._port, keepalive=60)
        self._client.loop_start()
        self._started = True
        if not self._connected.wait(self._connect_timeout_seconds):
            self.close()
            raise TimeoutError(
                f"MQTT connection timed out: {self._host}:{self._port}"
            )

    def publish(self, topic: str, payload: str, *, retain: bool = False) -> int:
        if not self._started:
            raise RuntimeError("MQTT publisher has not been started")

        info = self._client.publish(
            topic=topic,
            payload=payload.encode("utf-8"),
            qos=self._qos,
            retain=retain,
        )
        if info.rc != self._mqtt.MQTT_ERR_SUCCESS:
            raise RuntimeError(
                f"MQTT publish was rejected locally: rc={info.rc}, topic={topic}"
            )
        return int(info.mid)

    def close(self) -> None:
        if not self._started:
            return
        try:
            self._client.disconnect()
        finally:
            self._client.loop_stop()
            self._connected.clear()
            self._started = False

    def _on_connect(
        self,
        _client: Any,
        _userdata: Any,
        _flags: Any,
        reason_code: Any,
        _properties: Any,
    ) -> None:
        if getattr(reason_code, "is_failure", False):
            LOGGER.error("MQTT connection rejected: %s", reason_code)
            self._connected.clear()
            return
        LOGGER.info("MQTT connected to %s:%s", self._host, self._port)
        self._connected.set()

    def _on_disconnect(
        self,
        _client: Any,
        _userdata: Any,
        _disconnect_flags: Any,
        reason_code: Any,
        _properties: Any,
    ) -> None:
        self._connected.clear()
        if getattr(reason_code, "is_failure", False):
            LOGGER.warning("MQTT disconnected; reconnecting: %s", reason_code)
        else:
            LOGGER.info("MQTT disconnected: %s", reason_code)
