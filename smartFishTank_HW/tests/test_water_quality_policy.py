"""Boundary tests for pure water-quality classifications."""

import unittest

from auto_control import (
    classify_ammonia,
    classify_ph,
    classify_salinity,
    classify_temperature,
    normalize_ammonia_stage,
)
from sensor_math import voltage_to_ph


class WaterQualityPolicyTest(unittest.TestCase):
    def assert_classification(
        self,
        result,
        severity,
        code,
        direction=None,
    ):
        self.assertEqual(
            result,
            {
                "severity": severity,
                "direction": direction,
                "code": code,
            },
        )

    def test_ph_boundaries(self):
        cases = (
            (None, "UNKNOWN", "PH_UNKNOWN", None),
            (7.59, "DANGER", "PH_DANGER_LOW", "LOW"),
            (7.60, "DANGER", "PH_DANGER_LOW", "LOW"),
            (7.799, "DANGER", "PH_DANGER_LOW", "LOW"),
            (7.80, "WARNING", "PH_WARNING_LOW", "LOW"),
            (8.099, "WARNING", "PH_WARNING_LOW", "LOW"),
            (8.10, "NORMAL", "PH_NORMAL", None),
            (8.30, "NORMAL", "PH_NORMAL", None),
            (8.301, "WARNING", "PH_WARNING_HIGH", "HIGH"),
            (8.499, "WARNING", "PH_WARNING_HIGH", "HIGH"),
            (8.50, "DANGER", "PH_DANGER_HIGH", "HIGH"),
            (8.60, "DANGER", "PH_DANGER_HIGH", "HIGH"),
        )
        for value, severity, code, direction in cases:
            with self.subTest(value=value):
                self.assert_classification(
                    classify_ph(value),
                    severity,
                    code,
                    direction,
                )

    def test_ph_conversion_uses_686_and_401_reference_values(self):
        neutral_mv = 1500.0
        acid_mv = 2000.0
        self.assertAlmostEqual(
            voltage_to_ph(
                neutral_mv / 1000.0,
                neutral_mv,
                acid_mv,
                6.86,
                4.01,
            ),
            6.86,
        )
        self.assertAlmostEqual(
            voltage_to_ph(
                acid_mv / 1000.0,
                neutral_mv,
                acid_mv,
                6.86,
                4.01,
            ),
            4.01,
        )
        self.assertAlmostEqual(
            voltage_to_ph(
                1.75,
                neutral_mv,
                acid_mv,
                6.86,
                4.01,
            ),
            (6.86 + 4.01) / 2.0,
        )

    def test_ph_conversion_keeps_legacy_reference_defaults(self):
        self.assertAlmostEqual(
            voltage_to_ph(1.5, 1500.0, 2000.0),
            7.0,
        )
        self.assertAlmostEqual(
            voltage_to_ph(2.0, 1500.0, 2000.0),
            4.0,
        )

    def test_ph_requires_valid_calibrated_dict(self):
        unavailable = (
            {"value": 7.7, "valid": False, "calibrated": True},
            {"value": 7.7, "valid": True, "calibrated": False},
            {"value": 7.7, "valid": True},
        )
        for value in unavailable:
            with self.subTest(value=value):
                self.assert_classification(
                    classify_ph(value),
                    "UNKNOWN",
                    "PH_UNKNOWN",
                )

    def test_temperature_boundaries(self):
        cases = (
            (None, "UNKNOWN", "TEMPERATURE_UNKNOWN", None),
            (21.9, "DANGER", "TEMPERATURE_DANGER_LOW", "LOW"),
            (22.0, "DANGER", "TEMPERATURE_DANGER_LOW", "LOW"),
            (23.999, "DANGER", "TEMPERATURE_DANGER_LOW", "LOW"),
            (24.0, "NORMAL", "TEMPERATURE_NORMAL", None),
            (26.999, "NORMAL", "TEMPERATURE_NORMAL", None),
            (27.0, "WARNING", "TEMPERATURE_WARNING_HIGH", "HIGH"),
            (27.999, "WARNING", "TEMPERATURE_WARNING_HIGH", "HIGH"),
            (28.0, "DANGER", "TEMPERATURE_DANGER_HIGH", "HIGH"),
            (30.0, "DANGER", "TEMPERATURE_DANGER_HIGH", "HIGH"),
        )
        for value, severity, code, direction in cases:
            with self.subTest(value=value):
                self.assert_classification(
                    classify_temperature(value),
                    severity,
                    code,
                    direction,
                )

    def test_salinity_specific_gravity_boundaries(self):
        cases = (
            (None, "UNKNOWN", "SALINITY_UNKNOWN", None),
            (1.0179, "DANGER", "SALINITY_DANGER_LOW", "LOW"),
            (1.018, "DANGER", "SALINITY_DANGER_LOW", "LOW"),
            (1.0209, "DANGER", "SALINITY_DANGER_LOW", "LOW"),
            (1.021, "WARNING", "SALINITY_WARNING_LOW", "LOW"),
            (1.0239, "WARNING", "SALINITY_WARNING_LOW", "LOW"),
            (1.024, "NORMAL", "SALINITY_NORMAL", None),
            (1.026, "NORMAL", "SALINITY_NORMAL", None),
            (1.0261, "WARNING", "SALINITY_WARNING_HIGH", "HIGH"),
            (1.0279, "WARNING", "SALINITY_WARNING_HIGH", "HIGH"),
            (1.028, "DANGER", "SALINITY_DANGER_HIGH", "HIGH"),
            (1.030, "DANGER", "SALINITY_DANGER_HIGH", "HIGH"),
        )
        for value, severity, code, direction in cases:
            with self.subTest(value=value):
                self.assert_classification(
                    classify_salinity(value),
                    severity,
                    code,
                    direction,
                )

    def test_ammonia_normalization_and_classification(self):
        cases = (
            ("SAFE", "SAFE", "NORMAL", "AMMONIA_SAFE"),
            ("ALERT", "ALERT", "WARNING", "AMMONIA_ALERT"),
            ("ALTER", "ALERT", "WARNING", "AMMONIA_ALERT"),
            ("ALARM", "ALARM", "DANGER", "AMMONIA_ALARM"),
            ("TOXIC", "TOXIC", "CRITICAL", "AMMONIA_TOXIC"),
        )
        for value, normalized, severity, code in cases:
            with self.subTest(value=value):
                self.assertEqual(
                    normalize_ammonia_stage(value),
                    normalized,
                )
                self.assert_classification(
                    classify_ammonia(value),
                    severity,
                    code,
                )

        for value in (None, "INVALID"):
            with self.subTest(value=value):
                self.assertIsNone(normalize_ammonia_stage(value))
                self.assert_classification(
                    classify_ammonia(value),
                    "UNKNOWN",
                    "AMMONIA_UNKNOWN",
                )

    def test_ammonia_dict_must_be_confirmed_and_classified(self):
        valid = {
            "valid": True,
            "calibrated": True,
            "confirmed": True,
            "classificationStatus": "CLASSIFIED",
            "stage": "ALERT",
        }
        self.assertEqual(normalize_ammonia_stage(valid), "ALERT")
        for key in (
            "valid",
            "calibrated",
            "confirmed",
        ):
            value = dict(valid)
            value[key] = False
            with self.subTest(key=key):
                self.assertIsNone(normalize_ammonia_stage(value))
        value = dict(valid)
        value["classificationStatus"] = "STABILIZING"
        self.assertIsNone(normalize_ammonia_stage(value))

    def test_nan_is_unknown(self):
        nan = float("nan")
        self.assertEqual(classify_ph(nan)["severity"], "UNKNOWN")
        self.assertEqual(
            classify_temperature(nan)["severity"],
            "UNKNOWN",
        )
        self.assertEqual(
            classify_salinity(nan)["severity"],
            "UNKNOWN",
        )


if __name__ == "__main__":
    unittest.main()
