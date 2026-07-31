"""Connect automatic-control policy, GPIO and verified MQTT states."""

from auto_control import AutoControlEngine
from control_config import ControlConfig
import config
import topics


class AutoControlRuntime:
    def __init__(
        self,
        publish_json,
        controller,
        config_path=None,
        config_defaults=None,
        thresholds=None,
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
        )
        self.engine = AutoControlEngine()
        self.last_decision = self.engine.clear_disabled(self.config)
        self.pending_publish = set()

    def apply_config(self, payload):
        changed = self.config.apply(payload, persist=True)
        self.last_decision = self.engine.clear_disabled(self.config)
        self._apply_decision(self.last_decision)
        return changed

    def evaluate_compact(self, compact_payload, now_ms=None):
        readings = {
            "temperature": compact_payload.get("temperature"),
            "ph": compact_payload.get("ph"),
            "ammonia": compact_payload.get("ammonia"),
            "waterLevel": compact_payload.get("waterLevel") or {},
        }
        self.last_decision = self.engine.evaluate(
            readings,
            self.config,
            now_ms=now_ms,
        )
        self._apply_decision(self.last_decision)
        return dict(self.last_decision)

    def tick(self):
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
