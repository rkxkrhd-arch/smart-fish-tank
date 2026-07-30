"""Load and save device-specific sensor calibration."""

try:
    import ujson as json
except ImportError:
    import json

import config


DEFAULT = {
    "ph": {
        "calibrated": False,
        "neutralMv": 1500.0,
        "acidMv": 2000.0,
    },
}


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
    if abs(neutral_mv - acid_mv) < 10.0:
        raise ValueError("pH calibration points must differ by at least 10mV")
    result["neutralMv"] = neutral_mv
    result["acidMv"] = acid_mv
    result["calibrated"] = bool(result.get("calibrated", False))
    return result


def load_calibration(path=None):
    path = path or config.CALIBRATION_FILE
    result = _copy_default()
    try:
        with open(path, "r") as handle:
            loaded = json.loads(handle.read())
        if isinstance(loaded, dict):
            _merge(result, loaded)
        result["ph"] = _validated_ph(result.get("ph"))
    except OSError:
        pass
    except Exception as error:
        print("[ERROR] calibration_load_failed reason=%s" % error)
        result = _copy_default()
    return result


def save_calibration(calibration, path=None):
    path = path or config.CALIBRATION_FILE
    data = dict(calibration or {})
    data["ph"] = _validated_ph(data.get("ph"))
    with open(path, "w") as handle:
        handle.write(json.dumps(data))
    return data


def save_ph_calibration(neutral_mv, acid_mv, path=None):
    calibration = load_calibration(path)
    calibration["ph"] = _validated_ph(
        {
            "calibrated": True,
            "neutralMv": neutral_mv,
            "acidMv": acid_mv,
        }
    )
    return save_calibration(calibration, path)
