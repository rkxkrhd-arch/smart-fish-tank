"""Temperature and water-level inputs for the sensing firmware."""

import time

from machine import I2C, Pin

import config
from calibration import load_calibration
from drivers.ads1115 import ADS1115
from drivers.ina3221 import INA3221
from drivers.tcs34725 import TCS34725
from sensor_math import (
    AMMONIA_REFERENCE_LABELS,
    classify_ammonia,
    median,
    voltage_to_ph,
)


def _round(value, digits=4):
    return None if value is None else round(float(value), digits)


def _error(source, code, message):
    return {"source": source, "code": code, "message": str(message)}


class DebouncedInput:
    def __init__(self, pin_number, active_low=True, debounce_ms=100):
        self.pin = Pin(pin_number, Pin.IN, Pin.PULL_UP)
        self.active_low = bool(active_low)
        self.debounce_ms = int(debounce_ms)
        self._raw = self.pin.value()
        self._stable = self._raw
        self._changed_ms = time.ticks_ms()

    def tick(self):
        raw = self.pin.value()
        now = time.ticks_ms()
        if raw != self._raw:
            self._raw = raw
            self._changed_ms = now
        elif (
            raw != self._stable
            and time.ticks_diff(now, self._changed_ms) >= self.debounce_ms
        ):
            self._stable = raw
        return self.detected()

    def detected(self):
        return self._stable == 0 if self.active_low else self._stable == 1

    def raw(self):
        return int(self._stable)


class DS18B20Reader:
    CONVERSION_MS = 800

    def __init__(self, pin_number):
        import ds18x20
        import onewire

        self.bus = ds18x20.DS18X20(onewire.OneWire(Pin(pin_number)))
        self.roms = self.bus.scan()
        if not self.roms:
            raise OSError("no DS18B20 device found")
        self.latest = None
        self.valid = False
        self.error = "WAITING_FOR_FIRST_SAMPLE"
        self._started_ms = 0
        self._start_conversion()

    def _start_conversion(self):
        self.bus.convert_temp()
        self._started_ms = time.ticks_ms()

    def tick(self):
        if (
            time.ticks_diff(time.ticks_ms(), self._started_ms)
            < self.CONVERSION_MS
        ):
            return False
        try:
            values = [float(self.bus.read_temp(rom)) for rom in self.roms]
            valid_values = []
            for value in values:
                if (
                    config.MIN_VALID_TEMPERATURE_C
                    <= value
                    <= config.MAX_VALID_TEMPERATURE_C
                    and abs(value - 85.0) > 0.001
                ):
                    valid_values.append(value)
            if not valid_values:
                raise ValueError("DS18B20 returned no valid value")
            self.latest = sum(valid_values) / len(valid_values)
            self.valid = True
            self.error = None
        except Exception as error:
            self.valid = False
            self.error = str(error)
        finally:
            try:
                self._start_conversion()
            except Exception as error:
                self.valid = False
                self.error = str(error)
        return True


class SensorManager:
    def __init__(self):
        self.calibration = load_calibration()
        self.init_errors = []
        self.i2c = None
        self.i2c_addresses = []
        self.ads = None
        self.ina = None
        self.color = None
        self.temperature_reader = None
        self._ammonia_candidate_stage = None
        self._ammonia_candidate_count = 0
        self.level_names = (
            "tankNormal",
            "tankAbnormal",
            "freshwaterAvailable",
        )
        level_pins = {
            "tankNormal": config.PIN_LEVEL_TANK_NORMAL,
            "tankAbnormal": config.PIN_LEVEL_TANK_ABNORMAL,
            "freshwaterAvailable": config.PIN_LEVEL_FRESHWATER,
        }
        self.level_inputs = {}
        for name in self.level_names:
            try:
                self.level_inputs[name] = DebouncedInput(
                    level_pins[name],
                    config.LEVEL_ACTIVE_LOW[name],
                    config.LEVEL_DEBOUNCE_MS,
                )
            except Exception as error:
                self.init_errors.append(
                    _error(
                        "WATER_LEVEL.%s" % name,
                        "INIT_FAILED",
                        error,
                    )
                )
        self._init_i2c()
        try:
            self.temperature_reader = DS18B20Reader(config.PIN_DS18B20)
        except Exception as error:
            self.temperature_reader = None
            self.init_errors.append(
                _error("DS18B20", "INIT_FAILED", error)
            )

    def _clear_init_errors(self, sources):
        sources = set(sources)
        self.init_errors = [
            item
            for item in self.init_errors
            if item.get("source") not in sources
        ]

    def recover_missing(self):
        """Retry sensors that were unavailable during boot or later reset."""

        recovered = []
        needs_i2c = (
            self.i2c is None
            or self.ads is None
            or self.color is None
            or (
                config.INA_MEASUREMENT_CONFIGURED
                and self.ina is None
            )
        )
        if needs_i2c:
            previous = {
                "ADS1115": self.ads is not None,
                "INA3221": self.ina is not None,
                "TCS34725": self.color is not None,
            }
            self._clear_init_errors(
                ("I2C0", "ADS1115", "INA3221", "TCS34725")
            )
            self._init_i2c()
            current = {
                "ADS1115": self.ads is not None,
                "INA3221": self.ina is not None,
                "TCS34725": self.color is not None,
            }
            for name in current:
                if current[name] and not previous[name]:
                    recovered.append(name)

        if self.temperature_reader is None:
            self._clear_init_errors(("DS18B20",))
            try:
                self.temperature_reader = DS18B20Reader(
                    config.PIN_DS18B20
                )
                recovered.append("DS18B20")
            except Exception as error:
                self.init_errors.append(
                    _error("DS18B20", "INIT_FAILED", error)
                )

        level_pins = {
            "tankNormal": config.PIN_LEVEL_TANK_NORMAL,
            "tankAbnormal": config.PIN_LEVEL_TANK_ABNORMAL,
            "freshwaterAvailable": config.PIN_LEVEL_FRESHWATER,
        }
        for name in self.level_names:
            if name in self.level_inputs:
                continue
            source = "WATER_LEVEL.%s" % name
            self._clear_init_errors((source,))
            try:
                self.level_inputs[name] = DebouncedInput(
                    level_pins[name],
                    config.LEVEL_ACTIVE_LOW[name],
                    config.LEVEL_DEBOUNCE_MS,
                )
                recovered.append(source)
            except Exception as error:
                self.init_errors.append(
                    _error(source, "INIT_FAILED", error)
                )
        return recovered

    def _init_i2c(self):
        try:
            self.i2c = I2C(
                0,
                sda=Pin(config.PIN_I2C0_SDA),
                scl=Pin(config.PIN_I2C0_SCL),
                freq=config.I2C0_FREQUENCY,
            )
            self.i2c_addresses = self.i2c.scan()
        except Exception as error:
            self.i2c = None
            self.i2c_addresses = []
            self.init_errors.append(_error("I2C0", "INIT_FAILED", error))
            return

        if config.ADS1115_ADDRESS in self.i2c_addresses:
            try:
                self.ads = ADS1115(
                    self.i2c,
                    config.ADS1115_ADDRESS,
                    gain=config.ADS1115_GAIN_VOLTS,
                    data_rate=config.ADS1115_DATA_RATE,
                )
            except Exception as error:
                self.ads = None
                self.init_errors.append(
                    _error("ADS1115", "INIT_FAILED", error)
                )
        else:
            self.init_errors.append(
                _error(
                    "ADS1115",
                    "NOT_FOUND",
                    "I2C address 0x%02X not found"
                    % config.ADS1115_ADDRESS,
                )
            )

        if config.INA3221_ADDRESS in self.i2c_addresses:
            try:
                self.ina = INA3221(
                    self.i2c,
                    config.INA3221_ADDRESS,
                    shunt_ohms=config.INA_SHUNT_OHMS,
                )
            except Exception as error:
                self.ina = None
                if config.INA_MEASUREMENT_CONFIGURED:
                    self.init_errors.append(
                        _error("INA3221", "INIT_FAILED", error)
                    )
        else:
            if config.INA_MEASUREMENT_CONFIGURED:
                self.init_errors.append(
                    _error(
                        "INA3221",
                        "NOT_FOUND",
                        "I2C address 0x%02X not found"
                        % config.INA3221_ADDRESS,
                    )
                )

        if config.TCS34725_ADDRESS in self.i2c_addresses:
            try:
                self.color = TCS34725(
                    self.i2c,
                    config.TCS34725_ADDRESS,
                    integration_ms=config.TCS34725_INTEGRATION_MS,
                    gain=config.TCS34725_GAIN,
                )
            except Exception as error:
                self.color = None
                self.init_errors.append(
                    _error("TCS34725", "INIT_FAILED", error)
                )
        else:
            self.init_errors.append(
                _error(
                    "TCS34725",
                    "NOT_FOUND",
                    "I2C address 0x%02X not found"
                    % config.TCS34725_ADDRESS,
                )
            )

    def tick(self):
        for level in self.level_inputs.values():
            level.tick()
        if self.temperature_reader is not None:
            self.temperature_reader.tick()

    def _read_temperature(self):
        reader = self.temperature_reader
        if reader is None:
            return {
                "value": None,
                "unit": "C",
                "valid": False,
                "error": "DS18B20_NOT_AVAILABLE",
            }
        return {
            "value": _round(reader.latest, 2),
            "unit": "C",
            "valid": bool(reader.valid),
            "error": reader.error,
        }

    def _read_levels(self):
        result = {}
        for name in self.level_names:
            level = self.level_inputs.get(name)
            if level is None:
                result[name] = {
                    "detected": None,
                    "rawPinLevel": None,
                    "valid": False,
                    "error": "WATER_LEVEL_NOT_AVAILABLE",
                }
                continue
            try:
                detected = level.detected()
                raw_pin_level = level.raw()
                if detected is not True and detected is not False:
                    raise ValueError("water-level detected value must be boolean")
                if (
                    not isinstance(raw_pin_level, int)
                    or isinstance(raw_pin_level, bool)
                    or raw_pin_level not in (0, 1)
                ):
                    raise ValueError("water-level raw pin value must be 0 or 1")
                result[name] = {
                    "detected": detected,
                    "rawPinLevel": raw_pin_level,
                    "valid": True,
                    "error": None,
                }
            except Exception as error:
                result[name] = {
                    "detected": None,
                    "rawPinLevel": None,
                    "valid": False,
                    "error": str(error),
                }
        return result

    def read_water_levels(self):
        """Return debounced level inputs without blocking on analog sensors."""

        return self._read_levels()

    def _read_ph_input(self):
        ph_config = self.calibration.get("ph", {})
        calibrated = bool(ph_config.get("calibrated", False))
        if self.ads is None:
            return {
                "value": None,
                "unit": "pH",
                "voltage": None,
                "rawAdc": None,
                "valid": False,
                "calibrated": calibrated,
                "error": "ADS1115_NOT_AVAILABLE",
            }
        try:
            raw_values = []
            for _ in range(config.PH_SAMPLE_COUNT):
                raw_values.append(
                    self.ads.read_raw(config.ADS1115_PH_CHANNEL)
                )
            raw = median(raw_values)
            voltage = self.ads.raw_to_voltage(raw)
            if not (
                config.PH_MIN_VALID_OUTPUT_V
                <= voltage
                <= config.PH_MAX_VALID_OUTPUT_V
            ):
                raise ValueError(
                    "pH voltage out of valid range: %.4fV" % voltage
                )

            value = None
            error = "PH_NOT_CALIBRATED"
            if calibrated:
                value = voltage_to_ph(
                    voltage,
                    ph_config.get("neutralMv"),
                    ph_config.get("acidMv"),
                    ph_config.get("neutralPh", 7.0),
                    ph_config.get("acidPh", 4.0),
                )
                error = None

            return {
                "value": _round(value, 2),
                "unit": "pH",
                "voltage": _round(voltage, 4),
                "rawAdc": int(raw),
                "valid": True,
                "calibrated": calibrated,
                "error": error,
            }
        except Exception as error:
            return {
                "value": None,
                "unit": "pH",
                "voltage": None,
                "rawAdc": None,
                "valid": False,
                "calibrated": calibrated,
                "error": str(error),
            }

    def _read_ina3221(self):
        configured = bool(config.INA_MEASUREMENT_CONFIGURED)
        if self.ina is None:
            return {
                "configured": configured,
                "connected": False,
                "readSuccess": False,
                "address": "0x%02X" % config.INA3221_ADDRESS,
                "channels": [],
                "error": (
                    "INA3221_NOT_AVAILABLE" if configured else None
                ),
            }
        try:
            return {
                "configured": configured,
                "connected": True,
                "readSuccess": True,
                "address": "0x%02X" % config.INA3221_ADDRESS,
                "channels": self.ina.read_all(),
                "error": None,
            }
        except Exception as error:
            return {
                "configured": configured,
                "connected": True,
                "readSuccess": False,
                "address": "0x%02X" % config.INA3221_ADDRESS,
                "channels": [],
                "error": str(error),
            }

    def _read_color_median(self):
        sample_count = max(1, int(config.AMMONIA_SAMPLE_COUNT))
        samples = []
        for index in range(sample_count):
            samples.append(self.color.read_raw())
            if index + 1 < sample_count:
                time.sleep_ms(int(config.AMMONIA_SAMPLE_DELAY_MS))

        clear = int(median([item["clear"] for item in samples]))
        red = int(median([item["red"] for item in samples]))
        green = int(median([item["green"] for item in samples]))
        blue = int(median([item["blue"] for item in samples]))
        denominator = float(clear) if clear else 1.0
        max_count = int(samples[0]["maxCount"])
        saturation_limit = max(1, int(max_count * 0.99))

        return {
            "clear": clear,
            "red": red,
            "green": green,
            "blue": blue,
            "redRatio": red / denominator,
            "greenRatio": green / denominator,
            "blueRatio": blue / denominator,
            "maxCount": max_count,
            "saturated": (
                max(clear, red, green, blue) >= saturation_limit
            ),
            "sampleCount": sample_count,
        }

    def _stabilize_ammonia_stage(
        self,
        candidate_stage,
        candidate_valid,
    ):
        if not candidate_valid or candidate_stage is None:
            self._ammonia_candidate_stage = None
            self._ammonia_candidate_count = 0
            return False, 0

        if candidate_stage == self._ammonia_candidate_stage:
            self._ammonia_candidate_count += 1
        else:
            self._ammonia_candidate_stage = candidate_stage
            self._ammonia_candidate_count = 1

        required = max(1, int(config.AMMONIA_CONFIRM_SAMPLES))
        return (
            self._ammonia_candidate_count >= required,
            self._ammonia_candidate_count,
        )

    def _read_ammonia_input(self):
        ammonia_config = self.calibration.get("ammonia", {})
        calibrated = bool(
            ammonia_config.get("calibrated", False)
        )
        required_samples = max(
            1,
            int(config.AMMONIA_CONFIRM_SAMPLES),
        )
        if self.color is None:
            self._stabilize_ammonia_stage(None, False)
            return {
                "valid": False,
                "calibrated": calibrated,
                "stage": None,
                "confirmed": False,
                "stableSampleCount": 0,
                "requiredStableSamples": required_samples,
                "referenceLabel": None,
                "classificationStatus": "SENSOR_INVALID",
                "confidence": None,
                "distances": {},
                "raw": None,
                "error": "TCS34725_NOT_AVAILABLE",
            }
        try:
            raw = self._read_color_median()
            if raw["saturated"]:
                raise ValueError("TCS34725_SATURATED")
            if raw["clear"] < config.TCS34725_MIN_CLEAR:
                raise ValueError("TCS34725_TOO_DARK")

            (
                stage,
                status,
                confidence,
                distances,
                error,
            ) = classify_ammonia(raw, ammonia_config)
            confirmed, stable_count = self._stabilize_ammonia_stage(
                stage,
                status == "CLASSIFIED",
            )
            published_status = (
                "STABILIZING"
                if status == "CLASSIFIED" and not confirmed
                else status
            )

            rounded_distances = {}
            for name, value in distances.items():
                rounded_distances[name] = _round(value, 5)

            return {
                "valid": True,
                "calibrated": calibrated,
                "stage": stage,
                "confirmed": bool(confirmed),
                "stableSampleCount": int(stable_count),
                "requiredStableSamples": required_samples,
                "referenceLabel": AMMONIA_REFERENCE_LABELS.get(stage),
                "classificationStatus": published_status,
                "confidence": _round(confidence, 3),
                "distances": rounded_distances,
                "raw": raw,
                "error": error,
            }
        except Exception as error:
            self._stabilize_ammonia_stage(None, False)
            return {
                "valid": False,
                "calibrated": calibrated,
                "stage": None,
                "confirmed": False,
                "stableSampleCount": 0,
                "requiredStableSamples": required_samples,
                "referenceLabel": None,
                "classificationStatus": "SENSOR_INVALID",
                "confidence": None,
                "distances": {},
                "raw": None,
                "error": str(error),
            }

    def read_all(self):
        errors = list(self.init_errors)
        try:
            self.tick()
        except Exception as error:
            errors.append(_error("SENSORS", "TICK_FAILED", error))

        readers = (
            (
                "temperature",
                "DS18B20",
                self._read_temperature,
                {
                    "value": None,
                    "unit": "C",
                    "valid": False,
                    "error": "UNEXPECTED_READ_ERROR",
                },
            ),
            (
                "ph",
                "ADS1115",
                self._read_ph_input,
                {
                    "value": None,
                    "unit": "pH",
                    "voltage": None,
                    "rawAdc": None,
                    "valid": False,
                    "calibrated": False,
                    "error": "UNEXPECTED_READ_ERROR",
                },
            ),
            (
                "waterLevel",
                "WATER_LEVEL",
                self._read_levels,
                {
                    name: {
                        "detected": None,
                        "rawPinLevel": None,
                        "valid": False,
                        "error": "UNEXPECTED_READ_ERROR",
                    }
                    for name in self.level_names
                },
            ),
            (
                "ammoniaColor",
                "TCS34725",
                self._read_ammonia_input,
                {
                    "valid": False,
                    "calibrated": False,
                    "stage": None,
                    "confirmed": False,
                    "classificationStatus": "SENSOR_INVALID",
                    "raw": None,
                    "error": "UNEXPECTED_READ_ERROR",
                },
            ),
            (
                "ina3221",
                "INA3221",
                self._read_ina3221,
                {
                    "configured": bool(
                        config.INA_MEASUREMENT_CONFIGURED
                    ),
                    "connected": self.ina is not None,
                    "readSuccess": False,
                    "address": "0x%02X" % config.INA3221_ADDRESS,
                    "channels": [],
                    "error": "UNEXPECTED_READ_ERROR",
                },
            ),
        )

        result = {}
        for key, source, reader, fallback in readers:
            try:
                result[key] = reader()
            except Exception as error:
                fallback["error"] = str(error)
                result[key] = fallback
                errors.append(_error(source, "READ_FAILED", error))

        if not result["temperature"].get("valid"):
            errors.append(
                _error(
                    "DS18B20",
                    "READ_INVALID",
                    result["temperature"].get("error"),
                )
            )
        if not result["ph"].get("valid"):
            errors.append(
                _error(
                    "ADS1115",
                    "READ_INVALID",
                    result["ph"].get("error"),
                )
            )
        for name, level in result["waterLevel"].items():
            if not level.get("valid"):
                errors.append(
                    _error(
                        "WATER_LEVEL.%s" % name,
                        "READ_INVALID",
                        level.get("error"),
                    )
                )
        if not result["ammoniaColor"].get("valid"):
            errors.append(
                _error(
                    "TCS34725",
                    "READ_INVALID",
                    result["ammoniaColor"].get("error"),
                )
            )
        if (
            config.INA_MEASUREMENT_CONFIGURED
            and not result["ina3221"].get("readSuccess")
        ):
            errors.append(
                _error(
                    "INA3221",
                    "READ_INVALID",
                    result["ina3221"].get("error"),
                )
            )

        result["errors"] = errors
        return result

    def address_strings(self):
        return ["0x%02X" % value for value in self.i2c_addresses]
