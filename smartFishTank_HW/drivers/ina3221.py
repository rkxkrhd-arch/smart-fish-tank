"""Minimal INA3221 three-channel bus/current monitor driver."""

import time


class INA3221:
    REG_CONFIG = 0x00
    REG_SHUNT = (0x01, 0x03, 0x05)
    REG_BUS = (0x02, 0x04, 0x06)

    def __init__(self, i2c, address=0x40, shunt_ohms=(0.1, 0.1, 0.1)):
        if len(shunt_ohms) != 3:
            raise ValueError("three shunt values are required")
        self.i2c = i2c
        self.address = int(address)
        self.shunt_ohms = tuple(float(value) for value in shunt_ohms)
        if min(self.shunt_ohms) <= 0:
            raise ValueError("shunt resistance must be positive")

        # All 3 channels enabled, continuous shunt+bus conversion.
        self._write_u16(self.REG_CONFIG, 0x7127)
        time.sleep_ms(20)

    def _write_u16(self, register, value):
        self.i2c.writeto(
            self.address,
            bytes((register, (value >> 8) & 0xFF, value & 0xFF)),
        )

    def _read_u16(self, register):
        self.i2c.writeto(self.address, bytes((register,)), False)
        data = self.i2c.readfrom(self.address, 2)
        return (data[0] << 8) | data[1]

    @staticmethod
    def _signed(value):
        return value - 65536 if value & 0x8000 else value

    def read_channel(self, channel):
        index = int(channel) - 1
        if index not in (0, 1, 2):
            raise ValueError("INA3221 channel must be 1..3")

        shunt_register = self._signed(self._read_u16(self.REG_SHUNT[index]))
        bus_register = self._read_u16(self.REG_BUS[index])
        shunt_code = shunt_register >> 3
        bus_code = bus_register >> 3

        shunt_voltage_v = shunt_code * 40e-6
        bus_voltage_v = bus_code * 8e-3
        current_a = shunt_voltage_v / self.shunt_ohms[index]
        return {
            "channel": index + 1,
            "busVoltage": bus_voltage_v,
            "shuntVoltage": shunt_voltage_v,
            "current": current_a,
            "power": bus_voltage_v * current_a,
        }

    def read_all(self):
        return [self.read_channel(channel) for channel in (1, 2, 3)]
