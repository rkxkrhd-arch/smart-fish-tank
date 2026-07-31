from datetime import datetime, timezone
import json
import unittest
import uuid

from app.messaging.schemas import HeartbeatMessage, VisionMessage


class MessageSchemaTest(unittest.TestCase):
    def test_vision_message_matches_backend_contract(self) -> None:
        message = VisionMessage(
            tank_id=1,
            detected_at=datetime(2026, 7, 29, 6, 30, 5, tzinfo=timezone.utc),
            activity_level=42,
            abnormal_behavior=False,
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
        self.assertEqual(payload["detectedAt"], "2026-07-29T06:30:05.000Z")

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
                "sentAt": "2026-07-29T06:30:00.000Z",
            },
        )


if __name__ == "__main__":
    unittest.main()

