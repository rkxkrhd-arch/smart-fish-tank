"""Stateful LOW/NORMAL/HIGH activity decision with debounce."""

from __future__ import annotations

from datetime import datetime, timezone
from enum import Enum


class ActivityStatus(str, Enum):
    LOW = "LOW"
    NORMAL = "NORMAL"
    HIGH = "HIGH"


class ActivityStatusDetector:
    def __init__(
        self,
        *,
        low_activity_threshold: int,
        high_activity_threshold: int,
        low_duration_seconds: float,
        high_duration_seconds: float,
        recovery_seconds: float,
    ) -> None:
        self.low_activity_threshold = low_activity_threshold
        self.high_activity_threshold = high_activity_threshold
        self.low_duration_seconds = low_duration_seconds
        self.high_duration_seconds = high_duration_seconds
        self.recovery_seconds = recovery_seconds
        self._status = ActivityStatus.NORMAL
        self._candidate: ActivityStatus | None = None
        self._candidate_since: datetime | None = None

    @property
    def status(self) -> ActivityStatus:
        return self._status

    def evaluate(
        self,
        activity_level: int,
        *,
        reliable: bool,
        observed_at: datetime | None = None,
    ) -> ActivityStatus:
        now = observed_at or datetime.now(timezone.utc)
        if not reliable:
            self._status = ActivityStatus.NORMAL
            self._clear_candidate()
            return self._status

        target = self._target_status(activity_level)
        if target == self._status:
            self._clear_candidate()
            return self._status

        if target != self._candidate:
            self._candidate = target
            self._candidate_since = now

        required_seconds = self._required_duration(target)
        candidate_seconds = (
            (now - self._candidate_since).total_seconds()
            if self._candidate_since is not None
            else 0.0
        )
        if candidate_seconds >= required_seconds:
            self._status = target
            self._clear_candidate()
        return self._status

    def _target_status(self, activity_level: int) -> ActivityStatus:
        if activity_level <= self.low_activity_threshold:
            return ActivityStatus.LOW
        if activity_level >= self.high_activity_threshold:
            return ActivityStatus.HIGH
        return ActivityStatus.NORMAL

    def _required_duration(self, target: ActivityStatus) -> float:
        if target == ActivityStatus.LOW:
            return self.low_duration_seconds
        if target == ActivityStatus.HIGH:
            return self.high_duration_seconds
        return self.recovery_seconds

    def _clear_candidate(self) -> None:
        self._candidate = None
        self._candidate_since = None
