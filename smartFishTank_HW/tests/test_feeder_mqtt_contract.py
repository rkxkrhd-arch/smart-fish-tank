"""MQTT contract checks for manual and scheduled feeding results."""

import sys
import types
import unittest
from unittest.mock import patch

import topics
from feeder import command_result_payload

if "machine" not in sys.modules:
    machine = types.ModuleType("machine")
    machine.I2C = object
    machine.Pin = object
    sys.modules["machine"] = machine

from main import SmartFishTankApplication
from scheduler import FeederScheduler


class MemoryProcessedCommands:
    def __init__(self):
        self.items = {}

    def get(self, command_id):
        return self.items.get(command_id)

    def put(self, command_id, status, payload=None):
        self.items[command_id] = {
            "commandId": command_id,
            "status": status,
            "payload": payload,
        }


class BusyFeeder:
    busy = True


class FeederMqttContractTest(unittest.TestCase):
    def test_scheduled_command_id_uses_sched_prefix(self):
        scheduler = FeederScheduler.__new__(FeederScheduler)
        scheduler.version = 42
        scheduler.schedules = [
            {
                "hour": 9,
                "minute": 30,
                "targetPellets": 5,
            }
        ]
        scheduler.last_run = {}
        captured = []

        with patch("scheduler.is_time_valid", return_value=True), patch(
            "scheduler.local_time_tuple",
            return_value=(2026, 8, 6, 9, 30, 0, 0, 0),
        ), patch("scheduler.atomic_write_json"):
            scheduler.tick(
                lambda _item, command_id: captured.append(command_id) or True
            )

        self.assertEqual(captured, ["sched-42-2026-08-06T09:30"])
        self.assertFalse(captured[0].startswith("feed-"))

    def test_schedule_payload_uses_target_pellets_only(self):
        scheduler = FeederScheduler.__new__(FeederScheduler)

        normalized = scheduler._normalize(
            {"time": "09:30", "targetPellets": 5}
        )

        self.assertEqual(
            normalized,
            {"hour": 9, "minute": 30, "targetPellets": 5},
        )
        self.assertIsNone(
            scheduler._normalize(
                {"time": "09:30", "targetGrams": 0.2}
            )
        )
        self.assertIsNone(
            scheduler._normalize(
                {"time": "09:30", "durationMs": 500}
            )
        )
        self.assertIsNone(
            scheduler._normalize(
                {"time": "09:30", "targetPellets": 5.5}
            )
        )

    def test_result_payload_uses_boolean_success(self):
        success = command_result_payload("feed-123", True)
        failure = command_result_payload(
            "sched-42-2026-08-06T09:30",
            False,
            reason="FEEDER_BUSY",
        )

        self.assertEqual(
            success,
            {"commandId": "feed-123", "success": True},
        )
        self.assertEqual(
            failure,
            {
                "commandId": "sched-42-2026-08-06T09:30",
                "success": False,
                "reason": "FEEDER_BUSY",
            },
        )
        self.assertNotIn("status", success)
        self.assertNotIn("status", failure)

    def test_target_pellets_uses_device_calibration(self):
        application = SmartFishTankApplication.__new__(
            SmartFishTankApplication
        )
        application.calibration = {
            "feeder": {
                "calibrated": True,
                "pelletsPerSecond": 10.0,
            }
        }

        self.assertEqual(
            application._feeder_duration_ms({"targetPellets": 5}),
            500,
        )

        application.calibration["feeder"]["calibrated"] = False
        with self.assertRaisesRegex(ValueError, "calibration is required"):
            application._feeder_duration_ms({"targetPellets": 5})

    def test_scheduled_busy_publishes_failure_result(self):
        application = SmartFishTankApplication.__new__(
            SmartFishTankApplication
        )
        application.feeder = BusyFeeder()
        application.processed = MemoryProcessedCommands()
        application.calibration = {
            "feeder": {
                "calibrated": True,
                "pelletsPerSecond": 10.0,
            }
        }
        application.scheduler = type(
            "StoredSchedule",
            (),
            {
                "resolve_command": staticmethod(
                    lambda _payload: (
                        {
                            "targetPellets": 5,
                        },
                        None,
                    )
                )
            },
        )()
        published = []
        application._critical_publish = lambda *args, **kwargs: (
            published.append((args, kwargs)) or True
        )

        accepted, reason = application._start_feeding(
            {"commandId": "sched-42-2026-08-06T09:30"},
            source_override="SCHEDULE",
            retained=False,
        )

        self.assertFalse(accepted)
        self.assertEqual(reason, "FEEDER_BUSY")
        self.assertEqual(len(published), 1)
        args, kwargs = published[0]
        self.assertEqual(args[0], topics.FEEDER_RESULT)
        self.assertEqual(
            args[1],
            {
                "commandId": "sched-42-2026-08-06T09:30",
                "success": False,
                "reason": "FEEDER_BUSY",
            },
        )
        self.assertEqual(kwargs, {"qos": 1, "retain": False})
        self.assertEqual(
            application.processed.get(
                "sched-42-2026-08-06T09:30"
            )["status"],
            "REJECTED",
        )


if __name__ == "__main__":
    unittest.main()
