from datetime import datetime, timedelta, timezone
import unittest

from app.analytics.activity import ActivityAnalyzer
from app.vision.pipeline import VisionObservation
from app.vision.tracker import TrackedObject


def observation(
    observed_at: datetime,
    center_x: float | None,
) -> VisionObservation:
    track = None
    if center_x is not None:
        track = TrackedObject(
            track_id=1,
            class_id=0,
            confidence=0.9,
            x1=center_x - 10,
            y1=490,
            x2=center_x + 10,
            y2=510,
        )
    return VisionObservation(
        observed_at=observed_at,
        frame_width=1000,
        frame_height=1000,
        primary_track=track,
        tracked_objects=(track,) if track else (),
    )


class ActivityAnalyzerTest(unittest.TestCase):
    def test_calculates_normalized_activity(self) -> None:
        analyzer = ActivityAnalyzer(
            window_seconds=60,
            speed_for_100=0.10,
            min_detection_ratio=0.5,
            min_samples=2,
            max_track_gap_seconds=2,
            max_normalized_jump=0.35,
        )
        started_at = datetime(2026, 7, 29, tzinfo=timezone.utc)
        analyzer.observe(observation(started_at, 100))
        analyzer.observe(
            observation(started_at + timedelta(seconds=1), 200)
        )

        result = analyzer.snapshot(started_at + timedelta(seconds=1))

        self.assertTrue(result.reliable)
        self.assertGreater(result.activity_level, 0)
        self.assertEqual(result.detection_ratio, 1.0)

    def test_reports_unreliable_when_detection_ratio_is_low(self) -> None:
        analyzer = ActivityAnalyzer(
            window_seconds=60,
            speed_for_100=0.10,
            min_detection_ratio=0.75,
            min_samples=2,
            max_track_gap_seconds=2,
            max_normalized_jump=0.35,
        )
        started_at = datetime(2026, 7, 29, tzinfo=timezone.utc)
        analyzer.observe(observation(started_at, 100))
        analyzer.observe(
            observation(started_at + timedelta(seconds=1), None)
        )

        result = analyzer.snapshot(started_at + timedelta(seconds=1))

        self.assertFalse(result.reliable)
        self.assertEqual(result.detection_ratio, 0.5)


if __name__ == "__main__":
    unittest.main()

