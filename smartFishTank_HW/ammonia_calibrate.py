import time

from machine import I2C, Pin

import config
from calibration import load_calibration, save_calibration
from sensor_math import AMMONIA_STAGES, median, color_distance
from drivers.tcs34725 import TCS34725


def _round(value, digits=5):
    return round(float(value), digits)


def _capture_profile(sensor, stage):
    print("\n============================================================")
    print(stage, "reference capture")
    print("Place only the solid", stage, "reference color under the aperture.")
    print("Avoid text, black borders, white background and the center disk.")
    input("Press Enter when the position and light are fixed: ")

    discard_count = max(0, int(config.AMMONIA_CALIBRATION_DISCARD_COUNT))
    sample_count = max(5, int(config.AMMONIA_CALIBRATION_SAMPLE_COUNT))
    delay_ms = max(1, int(config.AMMONIA_CALIBRATION_SAMPLE_DELAY_MS))

    for _ in range(discard_count):
        sensor.read_raw()
        time.sleep_ms(delay_ms)

    samples = []
    for index in range(sample_count):
        sample = sensor.read_raw()
        if sample["saturated"]:
            raise RuntimeError(stage + " reference is saturated; block external light or lower gain")
        if sample["clear"] < config.TCS34725_MIN_CLEAR:
            raise RuntimeError(stage + " reference is too dark; align the light and aperture")
        samples.append(sample)
        print("%s %d/%d C=%d R=%d G=%d B=%d" % (
            stage,
            index + 1,
            sample_count,
            sample["clear"],
            sample["red"],
            sample["green"],
            sample["blue"],
        ))
        time.sleep_ms(delay_ms)

    clear = int(median([item["clear"] for item in samples]))
    red = int(median([item["red"] for item in samples]))
    green = int(median([item["green"] for item in samples]))
    blue = int(median([item["blue"] for item in samples]))
    denominator = float(clear) if clear else 1.0

    profile = {
        "redRatio": _round(red / denominator),
        "greenRatio": _round(green / denominator),
        "blueRatio": _round(blue / denominator),
        "clearMedian": clear,
        "redMedian": red,
        "greenMedian": green,
        "blueMedian": blue,
        "sampleCount": sample_count,
    }

    print(stage, "profile:", profile)
    return profile


def _print_profile_distances(profiles):
    print("\nReference profile distances")
    minimum = None
    for left_index in range(len(AMMONIA_STAGES)):
        for right_index in range(left_index + 1, len(AMMONIA_STAGES)):
            left = AMMONIA_STAGES[left_index]
            right = AMMONIA_STAGES[right_index]
            distance = color_distance(profiles[left], profiles[right])
            print("%s <-> %s: %.5f" % (left, right, distance))
            if minimum is None or distance < minimum:
                minimum = distance
    if minimum is not None and minimum < 0.03:
        print("WARNING: some reference colors are too close.")
        print("Improve the black light shield, aperture alignment and fixed white light, then recalibrate.")


def _save(calibration):
    save_calibration(calibration)
    print("\nSaved:", config.CALIBRATION_FILE)


def run():
    print("Seachem Ammonia Alert calibration")
    print("This calibration uses the four printed reference colors on the card.")
    print("Do not use RGB values copied from a phone photo or the Internet.")

    i2c = I2C(
        0,
        sda=Pin(config.PIN_I2C0_SDA),
        scl=Pin(config.PIN_I2C0_SCL),
        freq=config.I2C0_FREQUENCY,
    )
    addresses = i2c.scan()
    print("I2C0:", ["0x%02X" % value for value in addresses])
    if config.TCS34725_ADDRESS not in addresses:
        raise RuntimeError("TCS34725 address 0x29 not found")

    sensor = TCS34725(
        i2c,
        config.TCS34725_ADDRESS,
        integration_ms=config.TCS34725_INTEGRATION_MS,
        gain=config.TCS34725_GAIN,
    )
    print("TCS34725 ID: 0x%02X" % sensor.device_id())

    profiles = {}
    for stage in AMMONIA_STAGES:
        profiles[stage] = _capture_profile(sensor, stage)

    _print_profile_distances(profiles)

    calibration = load_calibration()
    ammonia = calibration.setdefault("ammonia", {})
    ammonia["calibrated"] = True
    ammonia["maxDistance"] = float(ammonia.get("maxDistance", 0.18))
    ammonia["minMargin"] = float(ammonia.get("minMargin", 0.012))
    ammonia["profiles"] = profiles
    _save(calibration)

    print("\nCalibration complete.")
    print("1. Put the sensor aperture back over the center indicator disk.")
    print("2. Stop this script.")
    print("3. Run main.py or reboot the Pico.")
    print("4. Act on a stage only when confirmed=true.")


try:
    run()
except KeyboardInterrupt:
    print("Calibration stopped")
except Exception as error:
    print("Calibration failed:", error)
    raise
