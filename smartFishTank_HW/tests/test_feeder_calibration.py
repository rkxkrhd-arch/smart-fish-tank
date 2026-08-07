"""Tests for feeder pellet-count calibration helpers."""

import json
import os
import tempfile
import unittest
from unittest.mock import patch

from calibration import load_calibration, save_feeder_calibration
from feeder_calibrate import (
    _dispense_once,
    calculate_pellets_per_second,
)


class FakePCA9685:
    def __init__(self):
        self.calls = []

    def servo_angle(self, channel, angle, min_us, max_us):
        self.calls.append(("angle", channel, angle, min_us, max_us))

    def channel_off(self, channel):
        self.calls.append(("off", channel))


class FeederCalibrationTest(unittest.TestCase):
    def test_one_trial_opens_for_exact_duration_then_closes(self):
        pca = FakePCA9685()
        sleeps = []

        with patch(
            "feeder_calibrate._sleep_ms",
            side_effect=lambda value: sleeps.append(value),
        ):
            _dispense_once(pca, 1_000)

        self.assertEqual(sleeps, [1_000, 350])
        self.assertEqual(pca.calls[0][0:3], ("angle", 0, 130))
        self.assertEqual(pca.calls[1][0:3], ("angle", 0, 140))
        self.assertEqual(pca.calls[2], ("off", 0))

    def test_calculates_rate_from_accumulated_trials(self):
        self.assertAlmostEqual(
            calculate_pellets_per_second(50, 500, 10),
            10.0,
        )

    def test_rejects_invalid_measurements(self):
        invalid_cases = (
            (0, 1_000, 10),
            (-1, 1_000, 10),
            (1.5, 1_000, 10),
            (1, 0, 10),
            (1, 1_000, 0),
            (float("nan"), 1_000, 10),
            (float("inf"), 1_000, 10),
        )
        for arguments in invalid_cases:
            with self.subTest(arguments=arguments):
                with self.assertRaises(ValueError):
                    calculate_pellets_per_second(*arguments)

    def test_saves_rate_without_discarding_other_calibration(self):
        with tempfile.TemporaryDirectory() as directory:
            path = os.path.join(directory, "calibration.json")
            with open(path, "w", encoding="utf-8") as handle:
                json.dump(
                    {
                        "ph": {
                            "calibrated": True,
                            "neutralMv": 1500.0,
                            "acidMv": 2000.0,
                            "neutralPh": 7.0,
                            "acidPh": 4.0,
                        }
                    },
                    handle,
                )

            save_feeder_calibration(
                10.0,
                path=path,
                metadata={
                    "runDurationMs": 500,
                    "runCount": 10,
                    "totalPellets": 50,
                },
            )
            saved = load_calibration(path)

            self.assertTrue(saved["ph"]["calibrated"])
            self.assertEqual(saved["ph"]["neutralMv"], 1500.0)
            self.assertAlmostEqual(
                saved["feeder"]["pelletsPerSecond"],
                10.0,
            )
            self.assertTrue(saved["feeder"]["calibrated"])
            self.assertEqual(
                saved["feeder"]["calibration"]["runCount"],
                10,
            )

    def test_old_mass_calibration_is_not_reused_for_pellets(self):
        with tempfile.TemporaryDirectory() as directory:
            path = os.path.join(directory, "calibration.json")
            with open(path, "w", encoding="utf-8") as handle:
                json.dump(
                    {"feeder": {"gramsPerSecond": 0.2}},
                    handle,
                )

            saved = load_calibration(path)

            self.assertFalse(saved["feeder"]["calibrated"])
            self.assertIsNone(saved["feeder"]["pelletsPerSecond"])
            self.assertNotIn("gramsPerSecond", saved["feeder"])


if __name__ == "__main__":
    unittest.main()
