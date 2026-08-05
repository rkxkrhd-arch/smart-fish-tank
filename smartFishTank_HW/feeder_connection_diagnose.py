"""Standalone PCA9685 and SG90 connection diagnosis for Pico 2 W.

This script does not start main.py, Wi-Fi, MQTT, sensors or automatic control.
It verifies the I2C device and PWM registers, then optionally performs a
physical 60 -> 120 -> 90 degree movement test on feeder channel 0.
"""

import time

from machine import I2C, Pin

import config
from drivers.pca9685 import PCA9685


PCA9685_ALL_CALL_ADDRESS = 0x70
PHYSICAL_TEST_ANGLES = (60, 120, 90)
PHYSICAL_TEST_HOLD_MS = 1000


def _pass(message):
    print("[PASS] " + message)


def _fail(message):
    print("[FAIL] " + message)


def _read_registers(i2c, address, register, length):
    i2c.writeto(address, bytes((register,)), False)
    return i2c.readfrom(address, length)


def _select_individual_address(addresses):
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
            "expected one PCA9685 individual address, found %s"
            % ["0x%02X" % value for value in candidates]
        )
    return candidates[0]


def _expected_prescale(frequency):
    value = int(
        round(25_000_000.0 / (4096.0 * float(frequency)) - 1.0)
    )
    return max(3, min(255, value))


def _expected_servo_counts(angle):
    angle = max(0.0, min(180.0, float(angle)))
    pulse_us = (
        float(config.FEEDER_MIN_US)
        + (
            float(config.FEEDER_MAX_US)
            - float(config.FEEDER_MIN_US)
        )
        * angle
        / 180.0
    )
    period_us = 1_000_000.0 / config.PCA9685_FREQUENCY_HZ
    return int(round(pulse_us / period_us * 4096.0))


def _check_channel_registers(i2c, address, channel, angle):
    register = PCA9685.LED0_ON_L + 4 * int(channel)
    data = _read_registers(i2c, address, register, 4)
    on_count = data[0] | ((data[1] & 0x0F) << 8)
    off_count = data[2] | ((data[3] & 0x0F) << 8)
    full_off = bool(data[3] & 0x10)
    expected = _expected_servo_counts(angle)
    if on_count != 0 or full_off or off_count != expected:
        raise RuntimeError(
            "channel register mismatch: on=%d off=%d fullOff=%s expectedOff=%d"
            % (on_count, off_count, full_off, expected)
        )
    _pass(
        "channel %d PWM readback angle=%d offCount=%d"
        % (channel, angle, off_count)
    )


def _physical_movement_test(pca, i2c, address):
    channel = config.FEEDER_CHANNEL
    print("[TEST] remove or loosen any mechanism that can jam the servo")
    print("[TEST] moving channel %d: 60 -> 120 -> 90 degrees" % channel)

    for angle in PHYSICAL_TEST_ANGLES:
        pca.servo_angle(
            channel,
            angle,
            config.FEEDER_MIN_US,
            config.FEEDER_MAX_US,
        )
        _check_channel_registers(
            i2c,
            address,
            channel,
            angle,
        )
        print("[TEST] commanded %d degrees" % angle)
        time.sleep_ms(PHYSICAL_TEST_HOLD_MS)


def run():
    print("=== PCA9685 / SG90 connection diagnosis ===")
    print("Stop main.py before running this file.")

    i2c = I2C(
        1,
        sda=Pin(config.PIN_I2C1_SDA),
        scl=Pin(config.PIN_I2C1_SCL),
        freq=config.I2C1_FREQUENCY,
    )
    addresses = i2c.scan()
    print(
        "[INFO] I2C1 addresses:",
        ["0x%02X" % address for address in addresses],
    )
    if not addresses:
        _fail("no I2C device; check VCC, GND, GP6 SDA and GP7 SCL")
        return False

    try:
        address = _select_individual_address(addresses)
    except Exception as error:
        _fail(str(error))
        return False

    _pass("PCA9685 individual address 0x%02X" % address)
    if PCA9685_ALL_CALL_ADDRESS in addresses:
        _pass("PCA9685 All Call address 0x70")

    pca = None
    channel = config.FEEDER_CHANNEL
    try:
        pca = PCA9685(
            i2c,
            address=address,
            frequency=config.PCA9685_FREQUENCY_HZ,
        )
        pca.channel_off(channel)

        mode1 = _read_registers(i2c, address, PCA9685.MODE1, 1)[0]
        mode2 = _read_registers(i2c, address, PCA9685.MODE2, 1)[0]
        prescale = _read_registers(
            i2c,
            address,
            PCA9685.PRESCALE,
            1,
        )[0]
        expected_prescale = _expected_prescale(
            config.PCA9685_FREQUENCY_HZ
        )

        if mode1 & 0x10:
            raise RuntimeError("PCA9685 remains in SLEEP mode")
        _pass("MODE1 awake: 0x%02X" % mode1)
        if not (mode2 & 0x04):
            raise RuntimeError(
                "MODE2 output driver is not enabled: 0x%02X" % mode2
            )
        _pass("MODE2 output driver: 0x%02X" % mode2)
        if prescale != expected_prescale:
            raise RuntimeError(
                "prescale=%d expected=%d"
                % (prescale, expected_prescale)
            )
        _pass(
            "PWM frequency %d Hz prescale=%d"
            % (config.PCA9685_FREQUENCY_HZ, prescale)
        )

        answer = input(
            "Run physical servo movement test? type YES: "
        ).strip().upper()
        if answer != "YES":
            print("[INFO] physical movement test skipped")
            return True

        _physical_movement_test(pca, i2c, address)
        moved = input("Did the servo move? y/n: ").strip().lower()
        if moved == "y":
            _pass("PCA9685 control and physical servo movement")
            return True

        _fail("PWM registers are correct but the servo did not move")
        print("[CHECK] measure about 5V between channel V+ and GND")
        print("[CHECK] connect PCA9685 OE directly to GND")
        print("[CHECK] servo wires: orange=PWM red=V+ brown=GND")
        print("[CHECK] try another servo or another PCA9685 channel")
        return False
    except Exception as error:
        _fail(str(error))
        return False
    finally:
        if pca is not None:
            try:
                pca.channel_off(channel)
            except Exception:
                pass
        print("[SAFE] feeder channel PWM OFF")


if __name__ == "__main__":
    run()
