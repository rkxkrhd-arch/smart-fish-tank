"""Rolling-window fish movement and activity calculation."""

from __future__ import annotations

import math
from collections import deque
from dataclasses import dataclass
from datetime import datetime, timedelta, timezone

from app.vision.pipeline import VisionObservation


@dataclass(frozen=True)
class ActivitySnapshot:
    activity_level: int
    normalized_distance: float
    average_normalized_speed: float
    detection_ratio: float
    sample_count: int
    reliable: bool


@dataclass(frozen=True)
class _Position:
    observed_at: datetime
    track_id: int | None
    x: float
    y: float
    frame_diagonal: float


class ActivityAnalyzer:
    def __init__(
        self,
        *,
        window_seconds: float,
        speed_for_100: float,
        min_detection_ratio: float,
        min_samples: int,
        max_track_gap_seconds: float,
        max_normalized_jump: float,
    ) -> None:
        self.window = timedelta(seconds=window_seconds)
        self.speed_for_100 = speed_for_100
        self.min_detection_ratio = min_detection_ratio
        self.min_samples = min_samples
        self.max_track_gap_seconds = max_track_gap_seconds
        self.max_normalized_jump = max_normalized_jump
        self._frames: deque[tuple[datetime, bool]] = deque()
        self._segments: deque[tuple[datetime, float]] = deque()
        self._previous: _Position | None = None

    def observe(self, observation: VisionObservation) -> None:
        now = observation.observed_at
        self._frames.append((now, observation.detected))
        track = observation.primary_track

        if track is not None:
            diagonal = math.hypot(
                observation.frame_width, observation.frame_height
            )
            current = _Position(
                observed_at=now,
                track_id=track.track_id,
                x=track.center_x,
                y=track.center_y,
                frame_diagonal=diagonal,
            )
            self._add_segment(current)
            self._previous = current

        self._evict(now)

    def snapshot(self, now: datetime | None = None) -> ActivitySnapshot:
        current_time = now or datetime.now(timezone.utc)
        self._evict(current_time)

        frame_count = len(self._frames)
        detected_count = sum(1 for _, detected in self._frames if detected)
        detection_ratio = (
            detected_count / frame_count if frame_count else 0.0
        )
        normalized_distance = sum(distance for _, distance in self._segments)

        if self._frames:
            observed_seconds = max(
                0.001,
                min(
                    self.window.total_seconds(),
                    (current_time - self._frames[0][0]).total_seconds(),
                ),
            )
        else:
            observed_seconds = self.window.total_seconds()

        average_speed = normalized_distance / observed_seconds
        activity_level = min(
            100,
            max(0, round(average_speed / self.speed_for_100 * 100)),
        )
        reliable = (
            detected_count >= self.min_samples
            and detection_ratio >= self.min_detection_ratio
        )
        return ActivitySnapshot(
            activity_level=activity_level,
            normalized_distance=normalized_distance,
            average_normalized_speed=average_speed,
            detection_ratio=detection_ratio,
            sample_count=detected_count,
            reliable=reliable,
        )

    def _add_segment(self, current: _Position) -> None:
        previous = self._previous
        if previous is None:
            return

        elapsed = (current.observed_at - previous.observed_at).total_seconds()
        same_track = (
            previous.track_id is None
            or current.track_id is None
            or previous.track_id == current.track_id
        )
        if elapsed <= 0 or elapsed > self.max_track_gap_seconds or not same_track:
            return

        diagonal = max(current.frame_diagonal, 1.0)
        distance = math.hypot(
            current.x - previous.x, current.y - previous.y
        ) / diagonal
        if distance <= self.max_normalized_jump:
            self._segments.append((current.observed_at, distance))

    def _evict(self, now: datetime) -> None:
        cutoff = now - self.window
        while self._frames and self._frames[0][0] < cutoff:
            self._frames.popleft()
        while self._segments and self._segments[0][0] < cutoff:
            self._segments.popleft()
        if self._previous and self._previous.observed_at < cutoff:
            self._previous = None

