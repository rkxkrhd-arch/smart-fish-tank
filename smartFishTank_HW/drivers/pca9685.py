"""Minimal PCA9685 PWM/servo driver."""

import time


class PCA9685:
    MODE1 = 0x00
    MODE2 = 0x01
    PRESCALE = 0xFE
    LED0_ON_L = 0x06

    def __init__(self, i2c, address=0x40, frequency=50):
        self.i2c = i2c
        self.address = address
        self._write8(self.MODE1, 0x00)
        self._write8(self.MODE2, 0x04)
        time.sleep_ms(5)
        self.set_frequency(frequency)

    def _write8(self, register, value):
        self.i2c.writeto(
            self.address,
            bytes((register, value & 0xFF)),
        )

    def _read8(self, register):
        self.i2c.writeto(self.address, bytes((register,)), False)
        return self.i2c.readfrom(self.address, 1)[0]

    def set_frequency(self, frequency):
        frequency = float(frequency)
        prescale = int(
            round(25_000_000.0 / (4096.0 * frequency) - 1.0)
        )
        prescale = max(3, min(255, prescale))
        old_mode = self._read8(self.MODE1)
        sleep_mode = (old_mode & 0x7F) | 0x10
        self._write8(self.MODE1, sleep_mode)
        self._write8(self.PRESCALE, prescale)
        self._write8(self.MODE1, old_mode)
        time.sleep_ms(5)
        self._write8(self.MODE1, old_mode | 0xA1)
        self.frequency = frequency

    def set_pwm(self, channel, on_count, off_count):
        channel = int(channel)
        if channel < 0 or channel > 15:
            raise ValueError("PCA9685 channel must be 0..15")
        register = self.LED0_ON_L + 4 * channel
        data = bytes(
            (
                on_count & 0xFF,
                (on_count >> 8) & 0x0F,
                off_count & 0xFF,
                (off_count >> 8) & 0x0F,
            )
        )
        self.i2c.writeto(
            self.address,
            bytes((register,)) + data,
        )

    def channel_off(self, channel):
        channel = int(channel)
        register = self.LED0_ON_L + 4 * channel
        self.i2c.writeto(
            self.address,
            bytes((register, 0, 0, 0, 0x10)),
        )

    def all_off(self):
        for channel in range(16):
            self.channel_off(channel)

    def servo_angle(self, channel, angle, min_us=600, max_us=2400):
        angle = max(0.0, min(180.0, float(angle)))
        pulse_us = (
            float(min_us)
            + (float(max_us) - float(min_us)) * angle / 180.0
        )
        period_us = 1_000_000.0 / self.frequency
        counts = int(round(pulse_us / period_us * 4096.0))
        counts = max(1, min(4095, counts))
        self.set_pwm(channel, 0, counts)
