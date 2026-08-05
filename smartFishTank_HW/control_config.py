"""Strict, recoverable runtime auto-control settings for MicroPython.

Backend -> Pico topic:
    smartfishtank/<aquarium_id>/control/config

Accepted payloads:
    {"water": true, "cooler": true, "air": true, "feeder": true}

or:
    {"autoControl": {"water": true, "cooler": true,
                     "air": true, "feeder": true}}

The four device-facing values map to the internal sensor policies. Thresholds
remain local firmware constants so a malformed message cannot change safety
limits. The previous sensor-facing keys remain readable for persisted-file
compatibility while the MQTT contract uses only the four documented keys.
"""

import os

import config as firmware_config

try:
    import ujson as json
except ImportError:
    import json


CONTROL_KEYS = (
    "temperature",
    "ph",
    "ammonia",
    "waterLevel",
    "feeder",
)

PAYLOAD_KEYS = (
    "water",
    "cooler",
    "air",
    "feeder",
)

# Hardware integration default: every supported policy is enabled. GPIO still
# starts OFF and each actuator requires valid sensor confirmation. Production
# boot can ignore the saved file until a retained backend message arrives.
DEFAULT_AUTO_CONTROL = {
    "temperature": True,
    "ph": True,
    "ammonia": True,
    "waterLevel": True,
    "feeder": True,
}

DEFAULT_THRESHOLDS = {
    "temperature": {
        "coolerOnC": firmware_config.TEMPERATURE_COOLER_ON_C,
        "coolerOffC": firmware_config.TEMPERATURE_COOLER_OFF_C,
        "confirmSamples": firmware_config.CONTROL_CONFIRM_SAMPLES,
        "feedLockC": firmware_config.TEMPERATURE_FEED_LOCK_C,
        "feedLockAfterMs": (
            firmware_config.TEMPERATURE_FEED_LOCK_AFTER_MS
        ),
        "feedUnlockBelowC": (
            firmware_config.TEMPERATURE_FEED_UNLOCK_BELOW_C
        ),
        "feedUnlockAfterMs": (
            firmware_config.TEMPERATURE_FEED_UNLOCK_AFTER_MS
        ),
    },
    "ph": {
        "airOnBelow": firmware_config.PH_AIR_ON_BELOW,
        "airOffAt": firmware_config.PH_AIR_OFF_AT_OR_ABOVE,
        "confirmSamples": firmware_config.CONTROL_CONFIRM_SAMPLES,
        "feedLockAfterMs": firmware_config.PH_FEED_LOCK_AFTER_MS,
        "feedUnlockAfterMs": firmware_config.PH_FEED_UNLOCK_AFTER_MS,
    },
    "ammonia": {
        "safeReleaseMs": firmware_config.AMMONIA_SAFE_RELEASE_MS,
    },
    "waterLevel": {
        "confirmSamples": firmware_config.WATER_LEVEL_CONFIRM_SAMPLES,
    },
}


def _atomic_write_json(path, value):
    temporary = path + ".tmp"
    backup = path + ".bak"

    with open(temporary, "w") as file:
        json.dump(value, file)
        try:
            file.flush()
        except Exception:
            pass

    try:
        os.remove(backup)
    except OSError:
        pass

    primary_moved = False
    try:
        os.rename(path, backup)
        primary_moved = True
    except OSError:
        pass

    try:
        os.rename(temporary, path)
    except Exception:
        if primary_moved:
            try:
                os.rename(backup, path)
            except OSError:
                pass
        raise

    try:
        os.remove(backup)
    except OSError:
        pass


def _boolean(value):
    if value is True or value is False:
        return value
    raise ValueError("auto-control value must be boolean")


def _settings_from_payload(payload):
    if not isinstance(payload, dict):
        raise ValueError("control config payload must be an object")

    outer_keys = set(payload)

    if "autoControl" in payload:
        unknown_outer = outer_keys - {"autoControl"}
        if unknown_outer:
            raise ValueError(
                "unknown control config key: %s"
                % sorted(unknown_outer)[0]
            )

        source = payload["autoControl"]
        if not isinstance(source, dict):
            raise ValueError("autoControl must be an object")
    else:
        source = payload

    source_keys = set(source)
    supported = set(CONTROL_KEYS) | set(PAYLOAD_KEYS)
    unknown = source_keys - supported

    if unknown:
        raise ValueError(
            "unknown auto-control key: %s" % sorted(unknown)[0]
        )

    if not source:
        raise ValueError(
            "at least one auto-control key is required"
        )

    device_specific = source_keys & {
        "water",
        "cooler",
        "air",
    }
    sensor_specific = source_keys & {
        "temperature",
        "ph",
        "ammonia",
        "waterLevel",
    }

    if device_specific and sensor_specific:
        raise ValueError(
            "device and legacy auto-control keys cannot be mixed"
        )

    if device_specific or source_keys == {"feeder"}:
        updates = {}

        if "cooler" in source:
            updates["temperature"] = _boolean(
                source["cooler"]
            )

        if "air" in source:
            air_enabled = _boolean(source["air"])
            updates["ph"] = air_enabled
            updates["ammonia"] = air_enabled

        if "water" in source:
            updates["waterLevel"] = _boolean(
                source["water"]
            )

        if "feeder" in source:
            updates["feeder"] = _boolean(
                source["feeder"]
            )

        return {
            key: updates[key]
            for key in CONTROL_KEYS
            if key in updates
        }

    return {
        key: _boolean(source[key])
        for key in CONTROL_KEYS
        if key in source
    }


def _read_valid_settings(path):
    try:
        with open(path, "r") as file:
            saved = json.load(file)
        return _settings_from_payload(saved)
    except Exception:
        return None


class ControlConfig:
    def __init__(
        self,
        path="/control_config.json",
        defaults=None,
        thresholds=None,
        load_saved=True,
    ):
        self.path = path
        self.auto_control = dict(DEFAULT_AUTO_CONTROL)

        if isinstance(defaults, dict):
            for key in CONTROL_KEYS:
                if key in defaults:
                    self.auto_control[key] = _boolean(
                        defaults[key]
                    )

        self.thresholds = thresholds or DEFAULT_THRESHOLDS

        if load_saved:
            self.load()

    def load(self):
        if not self.path:
            return False

        recovered_from = None
        settings = None

        for candidate in (
            self.path,
            self.path + ".bak",
            self.path + ".tmp",
        ):
            settings = _read_valid_settings(candidate)
            if settings is not None:
                recovered_from = candidate
                break

        if settings is None:
            return False

        changed = False

        for key, parsed in settings.items():
            if self.auto_control[key] == parsed:
                continue

            self.auto_control[key] = parsed
            changed = True

        if recovered_from != self.path:
            self.save()

        return changed

    def save(self):
        if not self.path:
            return

        _atomic_write_json(
            self.path,
            {
                "autoControl": dict(self.auto_control),
            },
        )

    def apply(self, payload, persist=True):
        updates = _settings_from_payload(payload)

        changed = []

        for key, parsed in updates.items():
            if self.auto_control[key] != parsed:
                self.auto_control[key] = parsed
                changed.append(key)

        if changed and persist:
            self.save()

        return changed

    def is_enabled(self, key):
        return bool(
            self.auto_control.get(key, False)
        )

    def snapshot(self):
        return dict(self.auto_control)