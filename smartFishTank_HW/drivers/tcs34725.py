"""Minimal TCS34725 RGBC color sensor driver."""

import time


class TCS34725:
    COMMAND = 0x80
    AUTO_INCREMENT = 0x20
    REG_ENABLE = 0x00
    REG_ATIME = 0x01
    REG_CONTROL = 0x0F
    REG_ID = 0x12
    REG_STATUS = 0x13
    REG_CDATAL = 0x14

    def __init__(self, i2c, address=0x29, integration_ms=50.4, gain=4):
        self.i2c = i2c
        self.address = int(address)
        gain_map = {1: 0, 4: 1, 16: 2, 60: 3}
        if gain not in gain_map:
            raise ValueError("TCS34725 gain must be 1, 4, 16 or 60")

        cycles = max(1, min(256, int(round(float(integration_ms) / 2.4))))
        self.integration_cycles = cycles
        self.integration_ms = cycles * 2.4
        self.max_count = min(65535, cycles * 1024)

        self._write8(self.REG_ATIME, 256 - cycles)
        self._write8(self.REG_CONTROL, gain_map[gain])
        self._write8(self.REG_ENABLE, 0x01)  # power on
        time.sleep_ms(3)
        self._write8(self.REG_ENABLE, 0x03)  # power + RGBC ADC
        time.sleep_ms(int(self.integration_ms) + 5)

    def _write8(self, register, value):
        self.i2c.writeto(self.address, bytes((self.COMMAND | register, value & 0xFF)))

    def _read(self, register, length):
        command = self.COMMAND | register
        if int(length) > 1:
            command |= self.AUTO_INCREMENT
        self.i2c.writeto(self.address, bytes((command,)), False)
        return self.i2c.readfrom(self.address, length)

    def device_id(self):
        return self._read(self.REG_ID, 1)[0]

    def data_ready(self):
        return bool(self._read(self.REG_STATUS, 1)[0] & 0x01)

    def read_raw(self):
        data = self._read(self.REG_CDATAL, 8)
        clear = data[0] | (data[1] << 8)
        red = data[2] | (data[3] << 8)
        green = data[4] | (data[5] << 8)
        blue = data[6] | (data[7] << 8)
        denominator = float(clear) if clear else 1.0
        saturation_limit = max(1, int(self.max_count * 0.99))
        saturated = max(clear, red, green, blue) >= saturation_limit
        return {
            "clear": clear,
            "red": red,
            "green": green,
            "blue": blue,
            "redRatio": red / denominator,
            "greenRatio": green / denominator,
            "blueRatio": blue / denominator,
            "maxCount": self.max_count,
            "saturated": saturated,
        }
