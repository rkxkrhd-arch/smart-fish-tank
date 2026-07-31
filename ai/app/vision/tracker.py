"""ByteTrack execution and Ultralytics result parsing."""

from __future__ import annotations

from dataclasses import dataclass
from typing import Any

from .detector import YoloDetector


@dataclass(frozen=True)
class TrackedObject:
    track_id: int | None
    class_id: int
    confidence: float
    x1: float
    y1: float
    x2: float
    y2: float

    @property
    def center_x(self) -> float:
        return (self.x1 + self.x2) / 2.0

    @property
    def center_y(self) -> float:
        return (self.y1 + self.y2) / 2.0


class ByteTrackTracker:
    def __init__(
        self,
        detector: YoloDetector,
        *,
        tracker_config: str = "bytetrack.yaml",
    ) -> None:
        self.detector = detector
        self.tracker_config = tracker_config
        self._primary_track_id: int | None = None

    def update(self, frame: Any) -> list[TrackedObject]:
        results = self.detector.track(
            frame, tracker_config=self.tracker_config
        )
        if not results:
            return []

        boxes = getattr(results[0], "boxes", None)
        if boxes is None or len(boxes) == 0:
            return []

        coordinates = boxes.xyxy.detach().cpu().tolist()
        confidences = boxes.conf.detach().cpu().tolist()
        class_ids = boxes.cls.detach().cpu().tolist()
        raw_ids = (
            boxes.id.detach().cpu().tolist()
            if boxes.id is not None
            else [None] * len(coordinates)
        )

        tracked: list[TrackedObject] = []
        for xyxy, confidence, class_id, track_id in zip(
            coordinates, confidences, class_ids, raw_ids
        ):
            tracked.append(
                TrackedObject(
                    track_id=int(track_id) if track_id is not None else None,
                    class_id=int(class_id),
                    confidence=float(confidence),
                    x1=float(xyxy[0]),
                    y1=float(xyxy[1]),
                    x2=float(xyxy[2]),
                    y2=float(xyxy[3]),
                )
            )
        return tracked

    def select_primary(
        self, tracked: list[TrackedObject]
    ) -> TrackedObject | None:
        if not tracked:
            return None

        if self._primary_track_id is not None:
            for candidate in tracked:
                if candidate.track_id == self._primary_track_id:
                    return candidate

        primary = max(tracked, key=lambda item: item.confidence)
        self._primary_track_id = primary.track_id
        return primary

