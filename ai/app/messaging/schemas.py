"""Backend-aligned MQTT payload schemas."""

from __future__ import annotations

import json
import uuid
from dataclasses import dataclass
from datetime import datetime, timedelta, timezone
from typing import Any

from app.analytics.anomaly import ActivityStatus
from app.config import TankId


KST = timezone(timedelta(hours=9), name="KST")


def _kst_iso8601(value: datetime) -> str:
    if value.tzinfo is None:
        raise ValueError("Timestamp must include timezone information")
    return value.astimezone(KST).isoformat(timespec="milliseconds")


@dataclass(frozen=True)
class VisionMessage:
    tank_id: TankId
    detected_at: datetime
    activity_level: int
    abnormal_behavior: ActivityStatus
    model: str
    correlation_id: uuid.UUID

    @classmethod
    def create(
        cls,
        *,
        tank_id: TankId,
        activity_level: int,
        abnormal_behavior: ActivityStatus,
        model: str,
        detected_at: datetime | None = None,
    ) -> "VisionMessage":
        return cls(
            tank_id=tank_id,
            detected_at=detected_at or datetime.now(timezone.utc),
            activity_level=activity_level,
            abnormal_behavior=abnormal_behavior,
            model=model,
            correlation_id=uuid.uuid4(),
        )

    def to_dict(self) -> dict[str, Any]:
        return {
            "tankId": self.tank_id,
            "detectedAt": _kst_iso8601(self.detected_at),
            "activityLevel": self.activity_level,
            "abnormalBehavior": self.abnormal_behavior.value,
            "model": self.model,
            "correlationId": str(self.correlation_id),
        }

    def to_json(self) -> str:
        return json.dumps(
            self.to_dict(), ensure_ascii=False, separators=(",", ":")
        )


@dataclass(frozen=True)
class HeartbeatMessage:
    tank_id: TankId
    sent_at: datetime
    device_type: str = "JETSON"

    @classmethod
    def create(
        cls, *, tank_id: TankId, sent_at: datetime | None = None
    ) -> "HeartbeatMessage":
        return cls(
            tank_id=tank_id,
            sent_at=sent_at or datetime.now(timezone.utc),
        )

    def to_dict(self) -> dict[str, Any]:
        return {
            "tankId": self.tank_id,
            "deviceType": self.device_type,
            "sentAt": _kst_iso8601(self.sent_at),
        }

    def to_json(self) -> str:
        return json.dumps(
            self.to_dict(), ensure_ascii=False, separators=(",", ":")
        )

