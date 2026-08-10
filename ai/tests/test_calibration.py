import json
from pathlib import Path
import tempfile
import unittest

from app.analytics.calibration import (
    calibrate_speed_for_100,
    load_jsonl_speeds,
    percentile,
)


class ActivityCalibrationTest(unittest.TestCase):
    def test_calibrates_p95_to_activity_80(self) -> None:
        result = calibrate_speed_for_100(
            [0.01, 0.02, 0.03, 0.04, 0.086],
            percentile_value=100,
            target_activity_level=80,
        )

        self.assertAlmostEqual(result.percentile_speed, 0.086)
        self.assertAlmostEqual(result.speed_for_100, 0.1075)

    def test_percentile_uses_linear_interpolation(self) -> None:
        self.assertAlmostEqual(percentile([0.0, 1.0], 95), 0.95)

    def test_loads_raw_speed_and_skips_unreliable_records(self) -> None:
        records = [
            {"averageNormalizedSpeed": 0.02, "reliable": True},
            {"averageNormalizedSpeed": 0.90, "reliable": False},
            {"average_normalized_speed": 0.04},
        ]
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "vision.jsonl"
            path.write_text(
                "".join(json.dumps(record) + "\n" for record in records),
                encoding="utf-8",
            )

            speeds = load_jsonl_speeds(path)

        self.assertEqual(speeds, [0.02, 0.04])

    def test_recovers_legacy_speed_from_activity_level(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "vision.jsonl"
            path.write_text(
                json.dumps({"activityLevel": 43}) + "\n",
                encoding="utf-8",
            )

            speeds = load_jsonl_speeds(
                path,
                source_speed_for_100=0.20,
            )

        self.assertEqual(len(speeds), 1)
        self.assertAlmostEqual(speeds[0], 0.086)


if __name__ == "__main__":
    unittest.main()
