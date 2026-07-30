"""Minimal ADS1115 single-ended ADC driver for MicroPython."""

import time


class ADS1115:
    REG_CONVERSION = 0x00
    REG_CONFIG = 0x01

    _PGA_BITS = {6.144: 0, 4.096: 1, 2.048: 2, 1.024: 3, 0.512: 4, 0.256: 5}
    _RATE_BITS = {8: 0, 16: 1, 32: 2, 64: 3, 128: 4, 250: 5, 475: 6, 860: 7}

    def __init__(self, i2c, address=0x48, gain=4.096, data_rate=128):
        if gain not in self._PGA_BITS:
            raise ValueError("unsupported ADS1115 gain")
        if data_rate not in self._RATE_BITS:
            raise ValueError("unsupported ADS1115 data rate")
        self.i2c = i2c
        self.address = int(address)
        self.gain = float(gain)
        self.data_rate = int(data_rate)

    def _write_register(self, register, value):
        self.i2c.writeto(
            self.address,
            bytes((register, (value >> 8) & 0xFF, value & 0xFF)),
        )

    def _read_register(self, register):
        self.i2c.writeto(self.address, bytes((register,)), False)
        data = self.i2c.readfrom(self.address, 2)
        return (data[0] << 8) | data[1]

    def read_raw(self, channel=0):
        channel = int(channel)
        if channel < 0 or channel > 3:
            raise ValueError("ADS1115 channel must be 0..3")
        mux = 4 + channel  # single-ended AINx relative to GND
        config_word = (
            (1 << 15)  # start single conversion
            | (mux << 12)
            | (self._PGA_BITS[self.gain] << 9)
            | (1 << 8)  # single-shot mode
            | (self._RATE_BITS[self.data_rate] << 5)
            | 0x0003    # comparator disabled
        )
        self._write_register(self.REG_CONFIG, config_word)
        time.sleep_ms(max(2, int(1000 / self.data_rate) + 2))
        value = self._read_register(self.REG_CONVERSION)
        return value - 65536 if value & 0x8000 else value

    def raw_to_voltage(self, raw):
        return float(raw) * self.gain / 32768.0

    def read_voltage(self, channel=0):
        return self.raw_to_voltage(self.read_raw(channel))
