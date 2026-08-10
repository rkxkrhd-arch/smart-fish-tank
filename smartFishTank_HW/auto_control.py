"""Pure automatic-control policy with no GPIO dependency."""

import time

import config as firmware_config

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


def _number(value, require_calibrated=False):
    if isinstance(value, dict):
        if value.get("valid") is not True:
            return None
        if require_calibrated and value.get("calibrated") is not True:
            return None
        value = value.get("value")
    if value is None:
        return None
    try:
        parsed = float(value)
    except (TypeError, ValueError):
        return None
    if parsed != parsed:
        return None
    try:
        if abs(parsed) == float("inf"):
            return None
    except Exception:
        pass
    return parsed


def _classification(severity, code, direction=None):
    return {
        "severity": severity,
        "direction": direction,
        "code": code,
    }


def _unknown(code):
    return _classification("UNKNOWN", code)


def classify_ph(value):
    """Classify an already validated pH value without controlling GPIO."""

    parsed = _number(value, require_calibrated=True)
    if parsed is None:
        return _unknown("PH_UNKNOWN")
    if parsed < firmware_config.PH_DANGER_LOW_BELOW:
        return _classification("DANGER", "PH_DANGER_LOW", "LOW")
    if parsed < firmware_config.PH_NORMAL_MIN:
        return _classification("WARNING", "PH_WARNING_LOW", "LOW")
    if parsed <= firmware_config.PH_NORMAL_MAX:
        return _classification("NORMAL", "PH_NORMAL")
    if parsed < firmware_config.PH_DANGER_HIGH_AT:
        return _classification("WARNING", "PH_WARNING_HIGH", "HIGH")
    return _classification("DANGER", "PH_DANGER_HIGH", "HIGH")


def classify_temperature(value):
    """Classify a validated water-temperature value in degrees Celsius."""

    parsed = _number(value)
    if parsed is None:
        return _unknown("TEMPERATURE_UNKNOWN")
    if parsed < firmware_config.TEMPERATURE_NORMAL_MIN_C:
        return _classification(
            "DANGER",
            "TEMPERATURE_DANGER_LOW",
            "LOW",
        )
    if parsed < firmware_config.TEMPERATURE_WARNING_HIGH_C:
        return _classification("NORMAL", "TEMPERATURE_NORMAL")
    if parsed < firmware_config.TEMPERATURE_DANGER_HIGH_C:
        return _classification(
            "WARNING",
            "TEMPERATURE_WARNING_HIGH",
            "HIGH",
        )
    return _classification(
        "DANGER",
        "TEMPERATURE_DANGER_HIGH",
        "HIGH",
    )


def classify_salinity(value):
    """Classify measured specific gravity; no sensor is assumed here."""

    parsed = _number(value)
    if parsed is None:
        return _unknown("SALINITY_UNKNOWN")
    if parsed < firmware_config.SALINITY_WARNING_LOW_SG:
        return _classification(
            "DANGER",
            "SALINITY_DANGER_LOW",
            "LOW",
        )
    if parsed < firmware_config.SALINITY_NORMAL_MIN_SG:
        return _classification(
            "WARNING",
            "SALINITY_WARNING_LOW",
            "LOW",
        )
    if parsed <= firmware_config.SALINITY_NORMAL_MAX_SG:
        return _classification("NORMAL", "SALINITY_NORMAL")
    if parsed < firmware_config.SALINITY_DANGER_HIGH_SG:
        return _classification(
            "WARNING",
            "SALINITY_WARNING_HIGH",
            "HIGH",
        )
    return _classification(
        "DANGER",
        "SALINITY_DANGER_HIGH",
        "HIGH",
    )


def _boolean(value):
    if value is True:
        return True
    if value is False:
        return False
    return None


def normalize_ammonia_stage(value):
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
    if normalized == "ALTER":
        normalized = "ALERT"
    if normalized in ("SAFE", "ALERT", "ALARM", "TOXIC"):
        return normalized
    return None


def classify_ammonia(value):
    stage = normalize_ammonia_stage(value)
    if stage is None:
        return _unknown("AMMONIA_UNKNOWN")
    if stage == "SAFE":
        return _classification("NORMAL", "AMMONIA_SAFE")
    if stage == "ALERT":
        return _classification("WARNING", "AMMONIA_ALERT")
    if stage == "ALARM":
        return _classification("DANGER", "AMMONIA_ALARM")
    return _classification("CRITICAL", "AMMONIA_TOXIC")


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
            "waterLow": 0,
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
        self._evaluate_ph(
            _number(readings.get("ph"), require_calibrated=True),
            config,
            now_ms,
        )
        self._evaluate_ammonia(
            normalize_ammonia_stage(readings.get("ammonia")),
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

    def enforce_water_level_safety(self, levels, config):
        """Immediately remove refill requests on stop or invalid signals.

        Low-level confirmation remains owned by the normal measurement cycle;
        this fast path only provides fail-safe OFF behavior between telemetry
        samples and therefore cannot start the pump by itself.
        """

        if not config.is_enabled("waterLevel"):
            self._clear_water_level()
            return self.resolve()
        if not isinstance(levels, dict):
            self._clear_water_level()
            return self.resolve()

        tank_normal = _boolean(levels.get("tankNormal"))
        freshwater_available = _boolean(
            levels.get("freshwaterAvailable")
        )
        if (
            tank_normal is None
            or freshwater_available is None
            or tank_normal is True
            or freshwater_available is False
        ):
            self._clear_water_level()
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

    def clear_sensor(self, sensor):
        """Remove every request owned by one invalid or stale sensor."""

        if sensor == "temperature":
            self._clear_temperature()
        elif sensor == "ph":
            self._clear_ph()
        elif sensor == "ammonia":
            self._clear_ammonia()
        elif sensor == "waterLevel":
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
        if value is None:
            self._clear_temperature()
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
        if value is None:
            # A single failed pH sample must not pulse the air pump OFF.
            # Preserve an already-applied pH request until the runtime's
            # sensor-stale deadline expires, but break consecutive-sample
            # confirmation and duration timers while the reading is invalid.
            self.counters["phInvalid"] += 1
            self.counters["phLow"] = 0
            self.counters["phRecovered"] = 0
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
        freshwater_available = _boolean(
            levels.get("freshwaterAvailable")
        )
        required = int(
            config.thresholds["waterLevel"]["confirmSamples"]
        )

        if tank_normal is None or freshwater_available is None:
            self._clear_water_level()
            return

        # Refill stops when the normal-level contact is reached or the source
        # reservoir becomes empty. tankAbnormal does not cancel active refill.
        if tank_normal is True or freshwater_available is False:
            self._clear_water_level()
            return

        if self.requests["waterPump"]["waterLevel"]:
            return

        # Starting still requires an unambiguous low-level state from both
        # tank contacts. The fast safety path never starts the pump itself.
        if tank_abnormal is None or tank_abnormal is True:
            self.counters["waterLow"] = 0
            return

        # Both tank sensors are false: water is below the normal threshold.
        self.counters["waterLow"] += 1
        if self.counters["waterLow"] >= required:
            self.requests["waterPump"]["waterLevel"] = True

    def _clear_water_level(self):
        self.requests["waterPump"]["waterLevel"] = False
        self.counters["waterLow"] = 0
