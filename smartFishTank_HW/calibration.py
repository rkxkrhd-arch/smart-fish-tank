"""Load and save device-specific sensor calibration."""

try:
    import ujson as json
except ImportError:
    import json

import config
from storage import atomic_write_json, read_json


DEFAULT = {
    "ph": {
        "calibrated": False,
        "neutralMv": 1500.0,
        "acidMv": 2000.0,
        # Missing reference values in an older calibration.json mean the
        # legacy pH 7.00 / 4.00 two-point calibration.
        "neutralPh": 7.0,
        "acidPh": 4.0,
    },
    "ammonia": {
        "calibrated": False,
        "maxDistance": 0.18,
        "minMargin": 0.012,
        "profiles": {
            "SAFE": None,
            "ALERT": None,
            "ALARM": None,
            "TOXIC": None,
        },
    },
    "feeder": {
        "gramsPerSecond": config.FEEDER_GRAMS_PER_SECOND_DEFAULT,
    },
}

AMMONIA_STAGES = ("SAFE", "ALERT", "ALARM", "TOXIC")


def _copy_default():
    return json.loads(json.dumps(DEFAULT))


def _merge(target, source):
    for key, value in source.items():
        if isinstance(value, dict) and isinstance(target.get(key), dict):
            _merge(target[key], value)
        else:
            target[key] = value
    return target


def _validated_ph(ph):
    result = dict(ph or {})
    neutral_mv = float(result.get("neutralMv"))
    acid_mv = float(result.get("acidMv"))
    neutral_ph = float(result.get("neutralPh", 7.0))
    acid_ph = float(result.get("acidPh", 4.0))
    if abs(neutral_mv - acid_mv) < 10.0:
        raise ValueError("pH calibration points must differ by at least 10mV")
    if not (0.0 <= neutral_ph <= 14.0 and 0.0 <= acid_ph <= 14.0):
        raise ValueError("pH reference values must be within 0..14")
    if abs(neutral_ph - acid_ph) < 0.1:
        raise ValueError("pH reference values must differ")
    result["neutralMv"] = neutral_mv
    result["acidMv"] = acid_mv
    result["neutralPh"] = neutral_ph
    result["acidPh"] = acid_ph
    result["calibrated"] = bool(result.get("calibrated", False))
    return result


def _validated_ammonia(ammonia):
    result = dict(ammonia or {})
    result["calibrated"] = bool(result.get("calibrated", False))
    result["maxDistance"] = float(result.get("maxDistance", 0.18))
    result["minMargin"] = float(result.get("minMargin", 0.012))
    if result["maxDistance"] <= 0:
        raise ValueError("ammonia maxDistance must be greater than zero")
    if result["minMargin"] < 0:
        raise ValueError("ammonia minMargin cannot be negative")

    profiles = dict(result.get("profiles") or {})
    for stage in AMMONIA_STAGES:
        profile = profiles.get(stage)
        if profile is None:
            if result["calibrated"]:
                raise ValueError("ammonia profile missing: %s" % stage)
            profiles[stage] = None
            continue
        normalized = dict(profile)
        for key in ("redRatio", "greenRatio", "blueRatio"):
            normalized[key] = float(normalized.get(key))
        profiles[stage] = normalized
    result["profiles"] = profiles
    return result


def load_calibration(path=None):
    path = path or config.CALIBRATION_FILE
    result = _copy_default()
    try:
        loaded = read_json(path, None)
        if isinstance(loaded, dict):
            _merge(result, loaded)
        result["ph"] = _validated_ph(result.get("ph"))
        result["ammonia"] = _validated_ammonia(
            result.get("ammonia")
        )
    except Exception as error:
        print("[ERROR] calibration_load_failed reason=%s" % error)
        result = _copy_default()
    return result


def save_calibration(calibration, path=None):
    path = path or config.CALIBRATION_FILE
    data = dict(calibration or {})
    data["ph"] = _validated_ph(data.get("ph"))
    data["ammonia"] = _validated_ammonia(data.get("ammonia"))
    atomic_write_json(path, data)
    return data


def save_ph_calibration(
    neutral_mv,
    acid_mv,
    path=None,
    neutral_ph=7.0,
    acid_ph=4.0,
):
    calibration = load_calibration(path)
    calibration["ph"] = _validated_ph(
        {
            "calibrated": True,
            "neutralMv": neutral_mv,
            "acidMv": acid_mv,
            "neutralPh": neutral_ph,
            "acidPh": acid_ph,
        }
    )
    return save_calibration(calibration, path)
