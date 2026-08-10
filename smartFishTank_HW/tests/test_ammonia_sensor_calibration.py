"""Tests for TCS34725 readings of printed ammonia reference colors."""

import unittest

from calibration import _validated_ammonia
from sensor_math import (
    AMMONIA_CALIBRATION_METHOD,
    aggregate_color_samples,
    classify_ammonia,
    profile_distance_pairs,
)


def _profiles():
    return {
        "SAFE": {
            "redRatio": 0.40,
            "greenRatio": 0.40,
            "blueRatio": 0.10,
        },
        "ALERT": {
            "redRatio": 0.34,
            "greenRatio": 0.45,
            "blueRatio": 0.14,
        },
        "ALARM": {
            "redRatio": 0.27,
            "greenRatio": 0.48,
            "blueRatio": 0.19,
        },
        "TOXIC": {
            "redRatio": 0.20,
            "greenRatio": 0.42,
            "blueRatio": 0.27,
        },
    }


class AmmoniaSensorCalibrationTest(unittest.TestCase):
    def test_aggregate_uses_each_real_sample_ratio(self):
        samples = [
            {
                "clear": 100,
                "red": 90,
                "green": 5,
                "blue": 5,
                "maxCount": 21504,
                "saturated": False,
            },
            {
                "clear": 200,
                "red": 20,
                "green": 100,
                "blue": 80,
                "maxCount": 21504,
                "saturated": False,
            },
            {
                "clear": 1000,
                "red": 500,
                "green": 300,
                "blue": 200,
                "maxCount": 21504,
                "saturated": False,
            },
        ]

        result = aggregate_color_samples(samples)

        self.assertEqual(result["clear"], 200)
        self.assertEqual(result["red"], 90)
        self.assertAlmostEqual(result["redRatio"], 0.5)
        self.assertAlmostEqual(result["greenRatio"], 0.3)
        self.assertAlmostEqual(result["blueRatio"], 0.2)
        self.assertAlmostEqual(result["clearSpreadRatio"], 4.5)
        self.assertEqual(result["sampleCount"], 3)

    def test_legacy_profiles_require_printed_reference_recalibration(self):
        result = _validated_ammonia(
            {
                "calibrated": True,
                "maxDistance": 0.18,
                "minMargin": 0.012,
                "profiles": _profiles(),
            }
        )

        self.assertFalse(result["calibrated"])
        self.assertTrue(result["requiresRecalibration"])

        stage, status, _, distances, error = classify_ammonia(
            _profiles()["SAFE"], result
        )
        self.assertIsNone(stage)
        self.assertEqual(status, "UNCALIBRATED")
        self.assertEqual(distances, {})
        self.assertEqual(error, "AMMONIA_RECALIBRATION_REQUIRED")

    def test_sensor_read_printed_profiles_are_used_for_classification(self):
        calibration = _validated_ammonia(
            {
                "calibrated": True,
                "method": AMMONIA_CALIBRATION_METHOD,
                "maxDistance": 0.18,
                "minMargin": 0.012,
                "profiles": _profiles(),
            }
        )

        stage, status, confidence, distances, error = classify_ammonia(
            {
                "redRatio": 0.399,
                "greenRatio": 0.401,
                "blueRatio": 0.101,
            },
            calibration,
        )

        self.assertEqual(stage, "SAFE")
        self.assertEqual(status, "CLASSIFIED")
        self.assertGreater(confidence, 0.0)
        self.assertEqual(set(distances), set(_profiles()))
        self.assertIsNone(error)

    def test_all_profile_pairs_are_checked(self):
        pairs = profile_distance_pairs(_profiles())

        self.assertEqual(len(pairs), 6)
        self.assertTrue(all(distance > 0 for _, _, distance in pairs))


if __name__ == "__main__":
    unittest.main()
