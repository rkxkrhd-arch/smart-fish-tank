"""Temperature and water-level inputs for the sensing firmware."""

import time

from machine import I2C, Pin

import config
from drivers.ads1115 import ADS1115
from drivers.ina3221 import INA3221
from drivers.tcs34725 import TCS34725


def _round(value, digits=4):
    return None if value is None else round(float(value), digits)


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
        self.i2c = None
        self.i2c_addresses = []
        self.ads = None
        self.ina = None
        self.color = None
        self.temperature_reader = None
        self.level_inputs = {
            "tankNormal": DebouncedInput(
                config.PIN_LEVEL_TANK_NORMAL,
                config.LEVEL_ACTIVE_LOW["tankNormal"],
                config.LEVEL_DEBOUNCE_MS,
            ),
            "tankAbnormal": DebouncedInput(
                config.PIN_LEVEL_TANK_ABNORMAL,
                config.LEVEL_ACTIVE_LOW["tankAbnormal"],
                config.LEVEL_DEBOUNCE_MS,
            ),
            "freshwaterAvailable": DebouncedInput(
                config.PIN_LEVEL_FRESHWATER,
                config.LEVEL_ACTIVE_LOW["freshwaterAvailable"],
                config.LEVEL_DEBOUNCE_MS,
            ),
        }
        self._init_i2c()
        try:
            self.temperature_reader = DS18B20Reader(config.PIN_DS18B20)
        except Exception:
            self.temperature_reader = None

    def _init_i2c(self):
        try:
            self.i2c = I2C(
                0,
                sda=Pin(config.PIN_I2C0_SDA),
                scl=Pin(config.PIN_I2C0_SCL),
                freq=config.I2C0_FREQUENCY,
            )
            self.i2c_addresses = self.i2c.scan()
        except Exception:
            self.i2c = None
            self.i2c_addresses = []
            return

        if config.ADS1115_ADDRESS in self.i2c_addresses:
            try:
                self.ads = ADS1115(
                    self.i2c,
                    config.ADS1115_ADDRESS,
                    gain=config.ADS1115_GAIN_VOLTS,
                    data_rate=config.ADS1115_DATA_RATE,
                )
            except Exception:
                self.ads = None

        if config.INA3221_ADDRESS in self.i2c_addresses:
            try:
                self.ina = INA3221(
                    self.i2c,
                    config.INA3221_ADDRESS,
                    shunt_ohms=config.INA_SHUNT_OHMS,
                )
            except Exception:
                self.ina = None

        if config.TCS34725_ADDRESS in self.i2c_addresses:
            try:
                self.color = TCS34725(
                    self.i2c,
                    config.TCS34725_ADDRESS,
                    integration_ms=config.TCS34725_INTEGRATION_MS,
                    gain=config.TCS34725_GAIN,
                )
            except Exception:
                self.color = None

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
        for name, level in self.level_inputs.items():
            detected = bool(level.detected())
            result[name] = {
                "detected": detected,
                "rawPinLevel": level.raw(),
                "valid": True,
            }
        return result

    def _read_ph_input(self):
        if self.ads is None:
            return {
                "value": None,
                "unit": "pH",
                "voltage": None,
                "rawAdc": None,
                "valid": False,
                "calibrated": False,
                "error": "ADS1115_NOT_AVAILABLE",
            }
        try:
            raw = self.ads.read_raw(config.ADS1115_PH_CHANNEL)
            voltage = self.ads.raw_to_voltage(raw)
            return {
                "value": None,
                "unit": "pH",
                "voltage": _round(voltage, 4),
                "rawAdc": int(raw),
                "valid": True,
                "calibrated": False,
                "error": "PH_NOT_CALIBRATED",
            }
        except Exception as error:
            return {
                "value": None,
                "unit": "pH",
                "voltage": None,
                "rawAdc": None,
                "valid": False,
                "calibrated": False,
                "error": str(error),
            }

    def _read_ina3221(self):
        if self.ina is None:
            return {
                "connected": False,
                "readSuccess": False,
                "address": "0x%02X" % config.INA3221_ADDRESS,
                "channels": [],
                "error": "INA3221_NOT_AVAILABLE",
            }
        try:
            return {
                "connected": True,
                "readSuccess": True,
                "address": "0x%02X" % config.INA3221_ADDRESS,
                "channels": self.ina.read_all(),
                "error": None,
            }
        except Exception as error:
            return {
                "connected": True,
                "readSuccess": False,
                "address": "0x%02X" % config.INA3221_ADDRESS,
                "channels": [],
                "error": str(error),
            }

    def _read_ammonia_input(self):
        if self.color is None:
            return {
                "valid": False,
                "calibrated": False,
                "stage": None,
                "confirmed": False,
                "classificationStatus": "SENSOR_INVALID",
                "raw": None,
                "error": "TCS34725_NOT_AVAILABLE",
            }
        try:
            raw = self.color.read_raw()
            return {
                "valid": True,
                "calibrated": False,
                "stage": None,
                "confirmed": False,
                "classificationStatus": "CALIBRATION_REQUIRED",
                "raw": raw,
                "error": "AMMONIA_NOT_CALIBRATED",
            }
        except Exception as error:
            return {
                "valid": False,
                "calibrated": False,
                "stage": None,
                "confirmed": False,
                "classificationStatus": "SENSOR_INVALID",
                "raw": None,
                "error": str(error),
            }

    def read_all(self):
        self.tick()
        return {
            "temperature": self._read_temperature(),
            "ph": self._read_ph_input(),
            "waterLevel": self._read_levels(),
            "ammoniaColor": self._read_ammonia_input(),
            "ina3221": self._read_ina3221(),
        }

    def address_strings(self):
        return ["0x%02X" % value for value in self.i2c_addresses]
