"""Standalone 0.5-second physical feeder test for Pico 2 W.

Run this file manually. It does not start Wi-Fi, MQTT, sensors, scheduling or
automatic control. The servo must use an external power supply with common GND.
"""

import time

from machine import I2C, Pin

import config
from drivers.pca9685 import PCA9685


TEST_DURATION_MS = 500
IDLE_SETTLE_MS = 500
TEST_IDLE_ANGLE = 140
TEST_ACTIVE_ANGLE = 130
PCA9685_ALL_CALL_ADDRESS = 0x70


def _select_pca9685_address(addresses):
    if config.PCA9685_ADDRESS in addresses:
        return config.PCA9685_ADDRESS
    candidates = [
        address
        for address in addresses
        if (
            0x40 <= address <= 0x7F
            and address != PCA9685_ALL_CALL_ADDRESS
        )
    ]
    if len(candidates) != 1:
        raise RuntimeError(
            "PCA9685 individual address could not be detected"
        )
    address = candidates[0]
    print(
        "[FEEDER TEST] configured 0x%02X not found; using 0x%02X"
        % (config.PCA9685_ADDRESS, address)
    )
    return address


def run():
    print("[FEEDER TEST] external servo power and common GND required")

    i2c = I2C(
        1,
        sda=Pin(config.PIN_I2C1_SDA),
        scl=Pin(config.PIN_I2C1_SCL),
        freq=config.I2C1_FREQUENCY,
    )
    addresses = i2c.scan()
    print(
        "[FEEDER TEST] I2C1 addresses:",
        ["0x%02X" % address for address in addresses],
    )
    address = _select_pca9685_address(addresses)

    pca = PCA9685(
        i2c,
        address=address,
        frequency=config.PCA9685_FREQUENCY_HZ,
    )
    channel = config.FEEDER_CHANNEL

    try:
        pca.channel_off(channel)
        pca.servo_angle(
            channel,
            TEST_IDLE_ANGLE,
            config.FEEDER_MIN_US,
            config.FEEDER_MAX_US,
        )
        time.sleep_ms(IDLE_SETTLE_MS)

        print(
            "[FEEDER TEST] opening %d -> %d degrees for %d ms"
            % (
                TEST_IDLE_ANGLE,
                TEST_ACTIVE_ANGLE,
                TEST_DURATION_MS,
            )
        )
        pca.servo_angle(
            channel,
            TEST_ACTIVE_ANGLE,
            config.FEEDER_MIN_US,
            config.FEEDER_MAX_US,
        )
        time.sleep_ms(TEST_DURATION_MS)

        pca.servo_angle(
            channel,
            TEST_IDLE_ANGLE,
            config.FEEDER_MIN_US,
            config.FEEDER_MAX_US,
        )
        time.sleep_ms(config.FEEDER_RETURN_SETTLE_MS)
        print("[FEEDER TEST] success")
    finally:
        pca.channel_off(channel)
        print("[FEEDER TEST] PWM OFF")


if __name__ == "__main__":
    run()
