"""Stateful low-activity anomaly decision with debounce and recovery."""

from __future__ import annotations

from datetime import datetime, timezone


class AnomalyDetector:
    def __init__(
        self,
        *,
        low_activity_threshold: int,
        low_duration_seconds: float,
        recovery_seconds: float,
    ) -> None:
        self.low_activity_threshold = low_activity_threshold
        self.low_duration_seconds = low_duration_seconds
        self.recovery_seconds = recovery_seconds
        self._low_since: datetime | None = None
        self._normal_since: datetime | None = None
        self._abnormal = False

    @property
    def abnormal(self) -> bool:
        return self._abnormal

    def evaluate(
        self,
        activity_level: int,
        *,
        reliable: bool,
        observed_at: datetime | None = None,
    ) -> bool:
        now = observed_at or datetime.now(timezone.utc)
        if not reliable:
            self._low_since = None
            self._normal_since = None
            self._abnormal = False
            return False

        if activity_level <= self.low_activity_threshold:
            self._normal_since = None
            if self._low_since is None:
                self._low_since = now
            if (
                now - self._low_since
            ).total_seconds() >= self.low_duration_seconds:
                self._abnormal = True
            return self._abnormal

        self._low_since = None
        if not self._abnormal:
            self._normal_since = None
            return False

        if self._normal_since is None:
            self._normal_since = now
        if (
            now - self._normal_since
        ).total_seconds() >= self.recovery_seconds:
            self._abnormal = False
            self._normal_since = None
        return self._abnormal
