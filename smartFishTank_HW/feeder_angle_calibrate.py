"""Interactive SG90 start-angle calibration for Pico 2 W.

Run this file manually after stopping main.py. It drives only PCA9685 channel 0
and never writes config.py or runtime configuration files.
"""

import time

from machine import I2C, Pin

import config
from drivers.pca9685 import PCA9685


MIN_ANGLE = 0
MAX_ANGLE = 180
DEFAULT_START_ANGLE = config.FEEDER_IDLE_ANGLE
MOVE_SETTLE_MS = 250
PCA9685_ALL_CALL_ADDRESS = 0x70


def _clamp_angle(value):
    return max(MIN_ANGLE, min(MAX_ANGLE, int(value)))


def _move(pca, angle):
    angle = _clamp_angle(angle)
    pca.servo_angle(
        config.FEEDER_CHANNEL,
        angle,
        config.FEEDER_MIN_US,
        config.FEEDER_MAX_US,
    )
    time.sleep_ms(MOVE_SETTLE_MS)
    print("[ANGLE] %d degrees" % angle)
    return angle


def _connect_pca9685():
    i2c = I2C(
        1,
        sda=Pin(config.PIN_I2C1_SDA),
        scl=Pin(config.PIN_I2C1_SCL),
        freq=config.I2C1_FREQUENCY,
    )
    addresses = i2c.scan()
    print(
        "[CALIBRATION] I2C1 addresses:",
        ["0x%02X" % address for address in addresses],
    )
    if config.PCA9685_ADDRESS in addresses:
        address = config.PCA9685_ADDRESS
    else:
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
            "[CALIBRATION] configured 0x%02X not found; using 0x%02X"
            % (config.PCA9685_ADDRESS, address)
        )

    return PCA9685(
        i2c,
        address=address,
        frequency=config.PCA9685_FREQUENCY_HZ,
    )


def _print_commands():
    print("Commands:")
    print("  +    : increase 1 degree")
    print("  -    : decrease 1 degree")
    print("  ++   : increase 5 degrees")
    print("  --   : decrease 5 degrees")
    print("  0..180: move to an exact angle")
    print("  show : print the current commanded angle")
    print("  select: choose this as FEEDER_IDLE_ANGLE and exit")
    print("  quit : exit without choosing")


def run():
    print("[CALIBRATION] stop main.py before continuing")
    print("[CALIBRATION] external servo power and common GND required")
    print("[CALIBRATION] do not force the powered servo by hand")

    pca = _connect_pca9685()
    channel = config.FEEDER_CHANNEL
    selected_angle = None

    try:
        pca.channel_off(channel)
        raw_angle = input(
            "Initial angle 0..180 [%d], or quit: "
            % DEFAULT_START_ANGLE
        ).strip().lower()
        if raw_angle in ("q", "quit"):
            return None

        current_angle = _clamp_angle(
            DEFAULT_START_ANGLE if not raw_angle else int(raw_angle)
        )
        current_angle = _move(pca, current_angle)
        _print_commands()

        while True:
            command = input("angle> ").strip().lower()
            if command == "+":
                current_angle = _move(pca, current_angle + 1)
            elif command == "-":
                current_angle = _move(pca, current_angle - 1)
            elif command == "++":
                current_angle = _move(pca, current_angle + 5)
            elif command == "--":
                current_angle = _move(pca, current_angle - 5)
            elif command == "show":
                print("[ANGLE] %d degrees" % current_angle)
            elif command in ("select", "save"):
                selected_angle = current_angle
                print(
                    "[CALIBRATION] selected: FEEDER_IDLE_ANGLE = %d"
                    % selected_angle
                )
                break
            elif command in ("q", "quit"):
                print("[CALIBRATION] cancelled")
                break
            else:
                try:
                    current_angle = _move(pca, int(command))
                except ValueError:
                    print("[CALIBRATION] unknown command")
                    _print_commands()
    finally:
        pca.channel_off(channel)
        print("[CALIBRATION] PWM OFF")

    return selected_angle


if __name__ == "__main__":
    run()
