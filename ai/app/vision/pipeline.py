"""Detection and tracking pipeline."""

from __future__ import annotations

from dataclasses import dataclass
from datetime import datetime, timezone
from typing import Any

from .tracker import ByteTrackTracker, TrackedObject


@dataclass(frozen=True)
class VisionObservation:
    observed_at: datetime
    frame_width: int
    frame_height: int
    primary_track: TrackedObject | None
    tracked_objects: tuple[TrackedObject, ...]

    @property
    def detected(self) -> bool:
        return self.primary_track is not None


class VisionPipeline:
    def __init__(self, tracker: ByteTrackTracker) -> None:
        self.tracker = tracker

    def process(
        self, frame: Any, *, observed_at: datetime | None = None
    ) -> VisionObservation:
        if frame is None or not hasattr(frame, "shape"):
            raise ValueError("A valid OpenCV frame is required")

        frame_height, frame_width = frame.shape[:2]
        tracked = self.tracker.update(frame)
        primary = self.tracker.select_primary(tracked)
        return VisionObservation(
            observed_at=observed_at or datetime.now(timezone.utc),
            frame_width=int(frame_width),
            frame_height=int(frame_height),
            primary_track=primary,
            tracked_objects=tuple(tracked),
        )

