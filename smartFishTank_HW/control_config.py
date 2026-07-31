"""Strict, recoverable per-sensor auto-control settings for MicroPython.

Backend -> Pico topic:
    smartfishtank/<aquarium_id>/control/config

Accepted payloads:
    {"temperature": true, "ph": true, "ammonia": true, "waterLevel": true}

or:
    {"autoControl": {"temperature": true, ...}}

Only the four documented runtime ON/OFF values are accepted. Thresholds remain
local firmware constants so a malformed message cannot change safety limits.
"""

import os

try:
    import ujson as json
except ImportError:
    import json


CONTROL_KEYS = (
    "temperature",
    "ph",
    "ammonia",
    "waterLevel",
)

# Safe first boot: sensing continues, but no actuator runs until a retained
# backend configuration is received or a previous local config is restored.
DEFAULT_AUTO_CONTROL = {
    "temperature": False,
    "ph": False,
    "ammonia": False,
    "waterLevel": False,
}

DEFAULT_THRESHOLDS = {
    "sensorInvalidReleaseSamples": 6,
    "temperature": {
        "coolerOnC": 26.2,
        "coolerOffC": 25.8,
        "confirmSamples": 3,
        "feedLockC": 27.0,
        "feedLockAfterMs": 30 * 60 * 1000,
        "feedUnlockBelowC": 26.0,
        "feedUnlockAfterMs": 15 * 1000,
    },
    "ph": {
        "airOnBelow": 7.9,
        "airOffAt": 8.0,
        "confirmSamples": 3,
        "feedLockAfterMs": 30 * 60 * 1000,
        "feedUnlockAfterMs": 15 * 1000,
    },
    "ammonia": {
        "unsafeSamples": 3,
        "safeReleaseMs": 30 * 60 * 1000,
    },
    "waterLevel": {
        "confirmSamples": 2,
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

    unknown = set(source) - set(CONTROL_KEYS)
    if unknown:
        raise ValueError(
            "unknown auto-control key: %s" % sorted(unknown)[0]
        )
    if not source:
        raise ValueError("at least one auto-control key is required")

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
    def __init__(self, path="/control_config.json", defaults=None, thresholds=None):
        self.path = path
        self.auto_control = dict(DEFAULT_AUTO_CONTROL)
        if isinstance(defaults, dict):
            for key in CONTROL_KEYS:
                if key in defaults:
                    self.auto_control[key] = _boolean(defaults[key])
        self.thresholds = thresholds or DEFAULT_THRESHOLDS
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
            {"autoControl": dict(self.auto_control)},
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
        return bool(self.auto_control.get(key, False))

    def snapshot(self):
        return dict(self.auto_control)
