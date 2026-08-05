"""Connect automatic-control policy, GPIO and verified MQTT states."""

import time

from auto_control import AutoControlEngine, normalize_ammonia_stage
from control_config import ControlConfig
import config
import topics


def _ticks_ms():
    function = getattr(time, "ticks_ms", None)
    if function:
        return function()
    return int(time.monotonic() * 1000)


def _ticks_diff(newer, older):
    function = getattr(time, "ticks_diff", None)
    if function:
        return function(newer, older)
    return int(newer - older)


def _valid_number(value):
    if value is None or value is True or value is False:
        return False
    try:
        parsed = float(value)
    except (TypeError, ValueError):
        return False
    if parsed != parsed:
        return False
    try:
        return abs(parsed) != float("inf")
    except Exception:
        return True


def _valid_compact_reading(sensor, value):
    if sensor in ("temperature", "ph"):
        return _valid_number(value)
    if sensor == "ammonia":
        return normalize_ammonia_stage(value) is not None
    if sensor == "waterLevel":
        tank_normal = (
            value.get("tankNormal")
            if isinstance(value, dict)
            else None
        )
        tank_abnormal = (
            value.get("tankAbnormal") if isinstance(value, dict) else None
        )
        freshwater_available = (
            value.get("freshwaterAvailable")
            if isinstance(value, dict)
            else None
        )
        return (
            isinstance(value, dict)
            and (tank_normal is True or tank_normal is False)
            and (tank_abnormal is True or tank_abnormal is False)
            and (
                freshwater_available is True
                or freshwater_available is False
            )
        )
    return False


class AutoControlRuntime:
    def __init__(
        self,
        publish_json,
        controller,
        config_path=None,
        config_defaults=None,
        thresholds=None,
        sensor_stale_ms=None,
        load_saved_config=True,
    ):
        self.publish_json = publish_json
        self.controller = controller
        if config_path is None:
            config_path = getattr(
                config,
                "CONTROL_CONFIG_FILE",
                "/control_config.json",
            )
        self.config = ControlConfig(
            path=config_path,
            defaults=config_defaults,
            thresholds=thresholds,
            load_saved=load_saved_config,
        )
        self.engine = AutoControlEngine()
        self.last_decision = self.engine.clear_disabled(self.config)
        self.pending_publish = set()
        if sensor_stale_ms is None:
            sensor_stale_ms = config.CONTROL_SENSOR_STALE_MS
        self.sensor_stale_ms = max(1, int(sensor_stale_ms))
        self.last_valid_ms = {
            "temperature": None,
            "ph": None,
            "ammonia": None,
            "waterLevel": None,
        }
        self.stale_sensors = set()

    def apply_config(self, payload):
        changed = self.config.apply(payload, persist=True)
        for sensor in changed:
            if (
                sensor in self.last_valid_ms
                and not self.config.is_enabled(sensor)
            ):
                self.last_valid_ms[sensor] = None
                self.stale_sensors.discard(sensor)
        self.last_decision = self.engine.clear_disabled(self.config)
        self._apply_decision(self.last_decision)
        return changed

    def evaluate_compact(self, compact_payload, now_ms=None):
        if now_ms is None:
            now_ms = _ticks_ms()
        readings = {
            "temperature": compact_payload.get("temperature"),
            "ph": compact_payload.get("ph"),
            "ammonia": compact_payload.get("ammonia"),
            "waterLevel": compact_payload.get("waterLevel") or {},
        }
        for sensor, value in readings.items():
            if _valid_compact_reading(sensor, value):
                self.last_valid_ms[sensor] = now_ms
                self.stale_sensors.discard(sensor)
        self.last_decision = self.engine.evaluate(
            readings,
            self.config,
            now_ms=now_ms,
        )
        self._apply_decision(self.last_decision)
        return dict(self.last_decision)

    def enforce_water_level_safety(self, levels, now_ms=None):
        """Apply the fast fail-safe OFF path for the refill pump."""

        if now_ms is None:
            now_ms = _ticks_ms()
        if _valid_compact_reading("waterLevel", levels):
            self.last_valid_ms["waterLevel"] = now_ms
            self.stale_sensors.discard("waterLevel")
        self.last_decision = self.engine.enforce_water_level_safety(
            levels,
            self.config,
        )
        self._apply_decision(self.last_decision)
        return dict(self.last_decision)

    def tick(self, now_ms=None):
        if now_ms is None:
            now_ms = _ticks_ms()
        stale_changed = self._expire_stale(now_ms)
        if stale_changed:
            self._apply_decision(self.last_decision)
        changes = self.controller.tick(self.last_decision)
        self._handle_changes(changes)
        self.retry_pending_states()
        return changes

    def can_feed(self):
        return self.engine.can_feed()

    def feed_lock_codes(self):
        return self.engine.feed_lock_codes()

    def feeder_interlock(self):
        codes = self.feed_lock_codes()
        if not codes:
            return None
        return "AUTO_CONTROL_FEED_LOCK:%s" % ",".join(codes)

    def state(self):
        return {
            "autoControl": self.config.snapshot(),
            "devices": self.controller.state(),
            "deviceHealth": self.controller.health(),
            "feedLocked": not self.can_feed(),
            "dryRun": self.controller.dry_run,
            "staleSensors": sorted(self.stale_sensors),
        }

    def publish_current_states(self):
        if self.controller.dry_run:
            return
        current = self.controller.state()
        health = self.controller.health()
        for device in self.controller.DEVICES:
            if (
                health["available"].get(device)
                and current.get(device) is not None
            ):
                self.pending_publish.add(device)
        self.retry_pending_states()

    def retry_pending_states(self, max_items=None):
        if self.controller.dry_run or not self.pending_publish:
            return
        if max_items is None:
            max_items = getattr(
                config,
                "MQTT_STATE_PUBLISHES_PER_LOOP",
                1,
            )
        max_items = max(1, int(max_items))
        current = self.controller.state()
        health = self.controller.health()
        attempted = 0
        for device in self.controller.DEVICES:
            if device not in self.pending_publish:
                continue
            if (
                not health["available"].get(device)
                or current.get(device) is None
            ):
                self.pending_publish.discard(device)
                continue
            if attempted >= max_items:
                break
            attempted += 1
            self._publish_device_state(device, current[device])

    def shutdown(self):
        self._handle_changes(self.controller.shutdown())
        self.retry_pending_states()

    def _expire_stale(self, now_ms):
        changed = False
        for sensor, measured_ms in self.last_valid_ms.items():
            if measured_ms is None or sensor in self.stale_sensors:
                continue
            if _ticks_diff(now_ms, measured_ms) < self.sensor_stale_ms:
                continue
            before = self.engine.resolve()
            self.engine.clear_sensor(sensor)
            self.stale_sensors.add(sensor)
            if self.engine.resolve() != before:
                changed = True
        self.last_decision = self.engine.resolve()
        return changed

    def _apply_decision(self, decision):
        changes = self.controller.apply(decision)
        self._handle_changes(changes)
        self.retry_pending_states()
        return changes

    def _handle_changes(self, changes):
        for change in changes:
            if not change.get("applied"):
                continue
            state = change.get("state")
            if state is not True and state is not False:
                continue
            self.pending_publish.add(change["device"])

    def _publish_device_state(self, device, enabled):
        if enabled is not True and enabled is not False:
            self.pending_publish.discard(device)
            return False
        topic = {
            "cooler": topics.DEVICE_COOLER,
            "air": topics.DEVICE_AIR,
            "waterPump": topics.DEVICE_WATER_PUMP,
        }[device]
        payload = {"state": "ON" if enabled else "OFF"}
        try:
            success = bool(
                self.publish_json(
                    topic,
                    payload,
                    qos=1,
                    retain=True,
                )
            )
        except Exception:
            success = False

        if success:
            self.pending_publish.discard(device)
        else:
            self.pending_publish.add(device)
        return success
