import os
import unittest
from unittest.mock import patch

from app.config import Settings


def required_environment() -> dict[str, str]:
    return {
        "TANK_ID": "1",
        "TANK_KEY": "e205",
        "MQTT_USERNAME": "jetson_e205",
        "MQTT_PASSWORD": "test-password",
    }


class SettingsTest(unittest.TestCase):
    def test_calculates_100_point_speed_from_p95_target(self) -> None:
        environment = required_environment()
        environment.update(
            {
                "ACTIVITY_P95_SPEED": "0.086",
                "ACTIVITY_P95_TARGET_LEVEL": "80",
                "ACTIVITY_SPEED_FOR_100": "0.20",
            }
        )
        with patch.dict(os.environ, environment, clear=True):
            settings = Settings.from_env()

        self.assertAlmostEqual(settings.activity_speed_for_100, 0.1075)

    def test_uses_legacy_scale_when_p95_is_not_configured(self) -> None:
        environment = required_environment()
        environment["ACTIVITY_SPEED_FOR_100"] = "0.15"
        with patch.dict(os.environ, environment, clear=True):
            settings = Settings.from_env()

        self.assertAlmostEqual(settings.activity_speed_for_100, 0.15)

    def test_rejects_overlapping_activity_thresholds(self) -> None:
        environment = required_environment()
        environment.update(
            {
                "LOW_ACTIVITY_THRESHOLD": "90",
                "HIGH_ACTIVITY_THRESHOLD": "80",
            }
        )
        with patch.dict(os.environ, environment, clear=True):
            with self.assertRaisesRegex(ValueError, "Activity thresholds"):
                Settings.from_env()


if __name__ == "__main__":
    unittest.main()
