from datetime import datetime, timezone
import json
import unittest
import uuid

from app.analytics.anomaly import ActivityStatus
from app.messaging.schemas import HeartbeatMessage, VisionMessage


class MessageSchemaTest(unittest.TestCase):
    def test_vision_message_matches_backend_contract(self) -> None:
        message = VisionMessage(
            tank_id=1,
            detected_at=datetime(2026, 7, 29, 6, 30, 5, tzinfo=timezone.utc),
            activity_level=42,
            abnormal_behavior=ActivityStatus.NORMAL,
            model="yolo26n-clownfish-v2",
            correlation_id=uuid.UUID(
                "79574a64-0545-4d12-b98e-d31467f179d5"
            ),
        )

        payload = json.loads(message.to_json())

        self.assertEqual(
            set(payload),
            {
                "tankId",
                "detectedAt",
                "activityLevel",
                "abnormalBehavior",
                "model",
                "correlationId",
            },
        )
        self.assertNotIn("objectCount", payload)
        self.assertNotIn("behaviorNote", payload)
        self.assertEqual(
            payload["detectedAt"], "2026-07-29T15:30:05.000+09:00"
        )
        self.assertEqual(payload["abnormalBehavior"], "NORMAL")
        self.assertIsInstance(payload["abnormalBehavior"], str)

    def test_heartbeat_message_matches_contract(self) -> None:
        message = HeartbeatMessage(
            tank_id=1,
            sent_at=datetime(2026, 7, 29, 6, 30, tzinfo=timezone.utc),
        )

        self.assertEqual(
            message.to_dict(),
            {
                "tankId": 1,
                "deviceType": "JETSON",
                "sentAt": "2026-07-29T15:30:00.000+09:00",
            },
        )

    def test_rejects_timestamp_without_timezone(self) -> None:
        message = VisionMessage(
            tank_id=1,
            detected_at=datetime(2026, 7, 29, 15, 30, 5),
            activity_level=42,
            abnormal_behavior=ActivityStatus.NORMAL,
            model="yolo26n-clownfish-v2",
            correlation_id=uuid.uuid4(),
        )

        with self.assertRaisesRegex(ValueError, "timezone"):
            message.to_dict()


if __name__ == "__main__":
    unittest.main()

