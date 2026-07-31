"""Pure automatic-control policy with no GPIO dependency."""

import time

UNSAFE_AMMONIA = ("ALERT", "ALARM", "TOXIC")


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


def _number(value):
    if isinstance(value, dict):
        if value.get("valid") is False:
            return None
        value = value.get("value")
    if value is None:
        return None
    try:
        return float(value)
    except (TypeError, ValueError):
        return None


def _boolean(value):
    if value is True:
        return True
    if value is False:
        return False
    return None


def _ammonia_stage(value):
    """Return only a sensor-confirmed classification.

    SensorManager owns the consecutive-sample confirmation. The automatic
    control policy consumes that confirmed result exactly once and must not
    apply a second sample counter.
    """

    if isinstance(value, dict):
        if not value.get("valid") or not value.get("calibrated"):
            return None
        if not value.get("confirmed"):
            return None
        if value.get("classificationStatus") != "CLASSIFIED":
            return None
        value = value.get("stage")
    if value is None:
        return None
    normalized = str(value).upper()
    if normalized in ("SAFE", "ALERT", "ALARM", "TOXIC"):
        return normalized
    return None


class AutoControlEngine:
    """Convert sensor readings into actuator requests and feed locks."""

    def __init__(self):
        self.requests = {
            "cooler": {"temperature": False},
            "air": {"ph": False, "ammonia": False},
            "waterPump": {"waterLevel": False},
        }
        self.feed_locks = {
            "temperature": False,
            "ph": False,
            "ammonia": False,
        }
        self.counters = {
            "temperatureHigh": 0,
            "temperatureRecovered": 0,
            "temperatureInvalid": 0,
            "phLow": 0,
            "phRecovered": 0,
            "phInvalid": 0,
            "waterHigh": 0,
            "waterClear": 0,
        }
        self.since = {
            "temperatureCritical": None,
            "temperatureUnlock": None,
            "phLow": None,
            "phUnlock": None,
            "ammoniaSafe": None,
        }

    def evaluate(self, readings, config, now_ms=None):
        if now_ms is None:
            now_ms = _ticks_ms()
        readings = readings or {}
        self._evaluate_temperature(
            _number(readings.get("temperature")),
            config,
            now_ms,
        )
        self._evaluate_ph(_number(readings.get("ph")), config, now_ms)
        self._evaluate_ammonia(
            _ammonia_stage(readings.get("ammonia")),
            config,
            now_ms,
        )

        levels = readings.get("waterLevel")
        if not isinstance(levels, dict):
            levels = readings.get("levels")
        if not isinstance(levels, dict):
            levels = {}
        self._evaluate_water_level(levels, config)
        return self.resolve()

    def clear_disabled(self, config):
        if not config.is_enabled("temperature"):
            self._clear_temperature()
        if not config.is_enabled("ph"):
            self._clear_ph()
        if not config.is_enabled("ammonia"):
            self._clear_ammonia()
        if not config.is_enabled("waterLevel"):
            self._clear_water_level()
        return self.resolve()

    def resolve(self):
        return {
            "cooler": any(self.requests["cooler"].values()),
            "air": any(self.requests["air"].values()),
            "waterPump": any(self.requests["waterPump"].values()),
        }

    def can_feed(self):
        return not any(self.feed_locks.values())

    def feed_lock_codes(self):
        result = []
        if self.feed_locks["temperature"]:
            result.append("TEMPERATURE")
        if self.feed_locks["ph"]:
            result.append("PH")
        if self.feed_locks["ammonia"]:
            result.append("AMMONIA")
        return result

    def snapshot(self):
        return {
            "decision": self.resolve(),
            "feedLocked": not self.can_feed(),
            "feedLocks": self.feed_lock_codes(),
        }

    def _evaluate_temperature(self, value, config, now_ms):
        if not config.is_enabled("temperature"):
            self._clear_temperature()
            return
        threshold = config.thresholds["temperature"]
        invalid_limit = config.thresholds["sensorInvalidReleaseSamples"]

        if value is None:
            self.counters["temperatureInvalid"] += 1
            if self.counters["temperatureInvalid"] >= invalid_limit:
                self.requests["cooler"]["temperature"] = False
                self.feed_locks["temperature"] = False
                self.since["temperatureCritical"] = None
                self.since["temperatureUnlock"] = None
            return

        self.counters["temperatureInvalid"] = 0
        if value >= float(threshold["coolerOnC"]):
            self.counters["temperatureHigh"] += 1
            self.counters["temperatureRecovered"] = 0
            if self.counters["temperatureHigh"] >= int(
                threshold["confirmSamples"]
            ):
                self.requests["cooler"]["temperature"] = True
        elif value <= float(threshold["coolerOffC"]):
            self.counters["temperatureRecovered"] += 1
            self.counters["temperatureHigh"] = 0
            if self.counters["temperatureRecovered"] >= int(
                threshold["confirmSamples"]
            ):
                self.requests["cooler"]["temperature"] = False
        else:
            self.counters["temperatureHigh"] = 0
            self.counters["temperatureRecovered"] = 0

        if value >= float(threshold["feedLockC"]):
            self.since["temperatureUnlock"] = None
            if self.since["temperatureCritical"] is None:
                self.since["temperatureCritical"] = now_ms
            elif _ticks_diff(
                now_ms,
                self.since["temperatureCritical"],
            ) >= int(threshold["feedLockAfterMs"]):
                self.feed_locks["temperature"] = True
        else:
            self.since["temperatureCritical"] = None

        if self.feed_locks["temperature"]:
            if value <= float(threshold["feedUnlockBelowC"]):
                if self.since["temperatureUnlock"] is None:
                    self.since["temperatureUnlock"] = now_ms
                elif _ticks_diff(
                    now_ms,
                    self.since["temperatureUnlock"],
                ) >= int(threshold["feedUnlockAfterMs"]):
                    self.feed_locks["temperature"] = False
                    self.since["temperatureUnlock"] = None
            else:
                self.since["temperatureUnlock"] = None

    def _clear_temperature(self):
        self.requests["cooler"]["temperature"] = False
        self.feed_locks["temperature"] = False
        for key in (
            "temperatureHigh",
            "temperatureRecovered",
            "temperatureInvalid",
        ):
            self.counters[key] = 0
        self.since["temperatureCritical"] = None
        self.since["temperatureUnlock"] = None

    def _evaluate_ph(self, value, config, now_ms):
        if not config.is_enabled("ph"):
            self._clear_ph()
            return
        threshold = config.thresholds["ph"]
        invalid_limit = config.thresholds["sensorInvalidReleaseSamples"]

        if value is None:
            self.counters["phInvalid"] += 1
            if self.counters["phInvalid"] >= invalid_limit:
                self.requests["air"]["ph"] = False
                self.feed_locks["ph"] = False
                self.since["phLow"] = None
                self.since["phUnlock"] = None
            return

        self.counters["phInvalid"] = 0
        if value < float(threshold["airOnBelow"]):
            self.counters["phLow"] += 1
            self.counters["phRecovered"] = 0
            if self.counters["phLow"] >= int(threshold["confirmSamples"]):
                self.requests["air"]["ph"] = True

            if self.since["phLow"] is None:
                self.since["phLow"] = now_ms
            elif _ticks_diff(
                now_ms,
                self.since["phLow"],
            ) >= int(threshold["feedLockAfterMs"]):
                self.feed_locks["ph"] = True
            self.since["phUnlock"] = None

        elif value >= float(threshold["airOffAt"]):
            self.counters["phRecovered"] += 1
            self.counters["phLow"] = 0
            self.since["phLow"] = None
            if self.counters["phRecovered"] >= int(
                threshold["confirmSamples"]
            ):
                self.requests["air"]["ph"] = False

            if self.feed_locks["ph"]:
                if self.since["phUnlock"] is None:
                    self.since["phUnlock"] = now_ms
                elif _ticks_diff(
                    now_ms,
                    self.since["phUnlock"],
                ) >= int(threshold["feedUnlockAfterMs"]):
                    self.feed_locks["ph"] = False
                    self.since["phUnlock"] = None
        else:
            self.counters["phLow"] = 0
            self.counters["phRecovered"] = 0
            self.since["phLow"] = None
            self.since["phUnlock"] = None

    def _clear_ph(self):
        self.requests["air"]["ph"] = False
        self.feed_locks["ph"] = False
        for key in ("phLow", "phRecovered", "phInvalid"):
            self.counters[key] = 0
        self.since["phLow"] = None
        self.since["phUnlock"] = None

    def _evaluate_ammonia(self, stage, config, now_ms):
        if not config.is_enabled("ammonia"):
            self._clear_ammonia()
            return
        threshold = config.thresholds["ammonia"]

        if stage is None:
            # Preserve an existing unsafe lock when a later reading is invalid.
            return

        if stage in UNSAFE_AMMONIA:
            self.since["ammoniaSafe"] = None
            self.requests["air"]["ammonia"] = True
            self.feed_locks["ammonia"] = True
            return

        if not self.requests["air"]["ammonia"] and not self.feed_locks[
            "ammonia"
        ]:
            self.since["ammoniaSafe"] = None
            return
        if self.since["ammoniaSafe"] is None:
            self.since["ammoniaSafe"] = now_ms
        elif _ticks_diff(
            now_ms,
            self.since["ammoniaSafe"],
        ) >= int(threshold["safeReleaseMs"]):
            self.requests["air"]["ammonia"] = False
            self.feed_locks["ammonia"] = False
            self.since["ammoniaSafe"] = None

    def _clear_ammonia(self):
        self.requests["air"]["ammonia"] = False
        self.feed_locks["ammonia"] = False
        self.since["ammoniaSafe"] = None

    def _evaluate_water_level(self, levels, config):
        if not config.is_enabled("waterLevel"):
            self._clear_water_level()
            return

        tank_normal = _boolean(levels.get("tankNormal"))
        tank_abnormal = _boolean(levels.get("tankAbnormal"))
        required = int(
            config.thresholds["waterLevel"]["confirmSamples"]
        )

        if (
            tank_normal is None
            or tank_abnormal is None
            or tank_normal is False
        ):
            self._clear_water_level()
            return

        if tank_abnormal is True:
            self.counters["waterHigh"] += 1
            self.counters["waterClear"] = 0
            if self.counters["waterHigh"] >= required:
                self.requests["waterPump"]["waterLevel"] = True
        else:
            self.counters["waterClear"] += 1
            self.counters["waterHigh"] = 0
            if self.counters["waterClear"] >= required:
                self.requests["waterPump"]["waterLevel"] = False

    def _clear_water_level(self):
        self.requests["waterPump"]["waterLevel"] = False
        self.counters["waterHigh"] = 0
        self.counters["waterClear"] = 0
