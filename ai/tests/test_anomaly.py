from datetime import datetime, timedelta, timezone
import unittest

from app.analytics.anomaly import ActivityStatus, ActivityStatusDetector


def detector() -> ActivityStatusDetector:
    return ActivityStatusDetector(
        low_activity_threshold=10,
        high_activity_threshold=90,
        low_duration_seconds=10,
        high_duration_seconds=6,
        recovery_seconds=5,
    )


class ActivityStatusDetectorTest(unittest.TestCase):
    def test_requires_duration_for_low_and_normal_recovery(self) -> None:
        status_detector = detector()
        started_at = datetime(2026, 7, 29, tzinfo=timezone.utc)

        self.assertEqual(
            status_detector.evaluate(
                5, reliable=True, observed_at=started_at
            ),
            ActivityStatus.NORMAL,
        )
        self.assertEqual(
            status_detector.evaluate(
                5,
                reliable=True,
                observed_at=started_at + timedelta(seconds=10),
            ),
            ActivityStatus.LOW,
        )
        self.assertEqual(
            status_detector.evaluate(
                40,
                reliable=True,
                observed_at=started_at + timedelta(seconds=11),
            ),
            ActivityStatus.LOW,
        )
        self.assertEqual(
            status_detector.evaluate(
                40,
                reliable=True,
                observed_at=started_at + timedelta(seconds=16),
            ),
            ActivityStatus.NORMAL,
        )

    def test_requires_duration_for_high(self) -> None:
        status_detector = detector()
        started_at = datetime(2026, 7, 29, tzinfo=timezone.utc)

        self.assertEqual(
            status_detector.evaluate(
                95, reliable=True, observed_at=started_at
            ),
            ActivityStatus.NORMAL,
        )
        self.assertEqual(
            status_detector.evaluate(
                95,
                reliable=True,
                observed_at=started_at + timedelta(seconds=5),
            ),
            ActivityStatus.NORMAL,
        )
        self.assertEqual(
            status_detector.evaluate(
                95,
                reliable=True,
                observed_at=started_at + timedelta(seconds=6),
            ),
            ActivityStatus.HIGH,
        )

    def test_candidate_timer_resets_when_activity_returns_to_normal(self) -> None:
        status_detector = detector()
        started_at = datetime(2026, 7, 29, tzinfo=timezone.utc)

        status_detector.evaluate(5, reliable=True, observed_at=started_at)
        status_detector.evaluate(
            40,
            reliable=True,
            observed_at=started_at + timedelta(seconds=5),
        )

        self.assertEqual(
            status_detector.evaluate(
                5,
                reliable=True,
                observed_at=started_at + timedelta(seconds=11),
            ),
            ActivityStatus.NORMAL,
        )

    def test_unreliable_detection_immediately_returns_normal(self) -> None:
        status_detector = detector()
        started_at = datetime(2026, 7, 29, tzinfo=timezone.utc)

        status_detector.evaluate(5, reliable=True, observed_at=started_at)
        self.assertEqual(
            status_detector.evaluate(
                5,
                reliable=True,
                observed_at=started_at + timedelta(seconds=10),
            ),
            ActivityStatus.LOW,
        )
        self.assertEqual(
            status_detector.evaluate(
                0,
                reliable=False,
                observed_at=started_at + timedelta(seconds=11),
            ),
            ActivityStatus.NORMAL,
        )
        self.assertEqual(status_detector.status, ActivityStatus.NORMAL)


if __name__ == "__main__":
    unittest.main()
