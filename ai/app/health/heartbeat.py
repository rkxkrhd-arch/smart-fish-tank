"""Periodic Jetson heartbeat publishing."""

from __future__ import annotations

import logging
import threading

from app.config import TankId
from app.messaging.mqtt_client import MqttPublisher
from app.messaging.schemas import HeartbeatMessage

LOGGER = logging.getLogger(__name__)


class HeartbeatPublisher:
    def __init__(
        self,
        *,
        mqtt: MqttPublisher,
        topic: str,
        tank_id: TankId,
        interval_seconds: float,
    ) -> None:
        self.mqtt = mqtt
        self.topic = topic
        self.tank_id = tank_id
        self.interval_seconds = interval_seconds
        self._stop = threading.Event()
        self._thread: threading.Thread | None = None

    def start(self) -> None:
        if self._thread and self._thread.is_alive():
            return
        self._stop.clear()
        self._thread = threading.Thread(
            target=self._run,
            name="mqtt-heartbeat",
            daemon=True,
        )
        self._thread.start()

    def stop(self) -> None:
        self._stop.set()
        if self._thread:
            self._thread.join(timeout=self.interval_seconds + 1)
            self._thread = None

    def _run(self) -> None:
        while not self._stop.is_set():
            try:
                message = HeartbeatMessage.create(tank_id=self.tank_id)
                mid = self.mqtt.publish(self.topic, message.to_json())
                LOGGER.debug("Heartbeat queued: mid=%s", mid)
            except Exception:
                LOGGER.exception("Heartbeat publish failed")
            self._stop.wait(self.interval_seconds)

