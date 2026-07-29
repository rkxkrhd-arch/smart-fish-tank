from datetime import datetime, timedelta, timezone
import unittest

from app.analytics.anomaly import AnomalyDetector


class AnomalyDetectorTest(unittest.TestCase):
    def test_requires_duration_and_recovery(self) -> None:
        detector = AnomalyDetector(
            low_activity_threshold=10,
            low_duration_seconds=10,
            recovery_seconds=5,
        )
        started_at = datetime(2026, 7, 29, tzinfo=timezone.utc)

        self.assertFalse(
            detector.evaluate(5, reliable=True, observed_at=started_at)
        )
        self.assertTrue(
            detector.evaluate(
                5,
                reliable=True,
                observed_at=started_at + timedelta(seconds=10),
            )
        )
        self.assertTrue(
            detector.evaluate(
                30,
                reliable=True,
                observed_at=started_at + timedelta(seconds=11),
            )
        )
        self.assertFalse(
            detector.evaluate(
                30,
                reliable=True,
                observed_at=started_at + timedelta(seconds=16),
            )
        )


if __name__ == "__main__":
    unittest.main()

