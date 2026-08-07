"""Feeder result publication checks for manual and scheduled runs."""

import sys
import types
import unittest


# main.py imports the Pico-only sensors module. These tests exercise methods
# that do not touch GPIO, so a minimal host-side machine module is sufficient.
if "machine" not in sys.modules:
    machine = types.ModuleType("machine")
    machine.I2C = object
    machine.Pin = object
    sys.modules["machine"] = machine

import topics
from main import SmartFishTankApplication


class FakeProcessedCommands:
    def __init__(self, items=None):
        self.items = list(items or [])

    def get(self, command_id):
        for item in reversed(self.items):
            if item.get("commandId") == command_id:
                return item
        return None

    def put(self, command_id, status, payload=None):
        self.items = [
            item
            for item in self.items
            if item.get("commandId") != command_id
        ]
        self.items.append(
            {
                "commandId": command_id,
                "status": status,
                "payload": payload,
            }
        )


class FakeFeeder:
    def __init__(self, events):
        self.events = list(events)

    def drain_events(self):
        events = self.events
        self.events = []
        return events


class FakeOutbox:
    def __init__(self):
        self.items = []

    def enqueue(self, topic, payload, qos=1, retain=False):
        self.items.append(
            {
                "topic": topic,
                "payload": payload,
                "qos": qos,
                "retain": retain,
            }
        )


def pending(command_id, source):
    return {
        "commandId": command_id,
        "status": "PENDING",
        "payload": {
            "commandId": command_id,
            "source": source,
        },
    }


class FeederResultTest(unittest.TestCase):
    def application_with_events(self, events, processed_items):
        application = SmartFishTankApplication.__new__(
            SmartFishTankApplication
        )
        application.feeder = FakeFeeder(events)
        application.processed = FakeProcessedCommands(processed_items)
        application.outbox = FakeOutbox()
        application.published = []

        def publish(topic, payload, qos=1, retain=False):
            application.published.append(
                {
                    "topic": topic,
                    "payload": payload,
                    "qos": qos,
                    "retain": retain,
                }
            )
            return True

        application._critical_publish = publish
        return application

    def assert_single_result(self, application, payload):
        self.assertEqual(
            application.published,
            [
                {
                    "topic": topics.FEEDER_RESULT,
                    "payload": payload,
                    "qos": 1,
                    "retain": False,
                }
            ],
        )

    def test_scheduled_feed_success_publishes_result(self):
        command_id = "schedule:2000000001:2026-08-05T15:00"
        application = self.application_with_events(
            [
                {
                    "commandId": command_id,
                    "source": "SCHEDULE",
                    "event": "COMPLETED",
                    "dryRun": False,
                    "reason": None,
                }
            ],
            [pending(command_id, "SCHEDULE")],
        )

        application._process_feeder_events()

        self.assert_single_result(
            application,
            {"commandId": command_id, "success": True},
        )
        self.assertEqual(
            application.processed.get(command_id)["status"],
            "SUCCESS",
        )

    def test_scheduled_feed_failure_publishes_result(self):
        command_id = "schedule:2000000001:2026-08-05T15:00"
        application = self.application_with_events(
            [
                {
                    "commandId": command_id,
                    "source": "SCHEDULE",
                    "event": "FAILED",
                    "dryRun": False,
                    "reason": "SERVO_RETURN_FAILED",
                }
            ],
            [pending(command_id, "SCHEDULE")],
        )

        application._process_feeder_events()

        self.assert_single_result(
            application,
            {
                "commandId": command_id,
                "success": False,
                "reason": "SERVO_RETURN_FAILED",
            },
        )
        self.assertEqual(
            application.processed.get(command_id)["status"],
            "FAILED",
        )

    def test_interrupted_scheduled_feed_is_saved_to_outbox(self):
        command_id = "schedule:2000000001:2026-08-05T15:00"
        application = self.application_with_events(
            [],
            [pending(command_id, "SCHEDULE")],
        )

        application._recover_interrupted_commands()

        self.assertEqual(
            application.outbox.items,
            [
                {
                    "topic": topics.FEEDER_RESULT,
                    "payload": {
                        "commandId": command_id,
                        "success": False,
                        "reason": "CONTROLLER_RESTARTED_DURING_COMMAND",
                    },
                    "qos": 1,
                    "retain": False,
                }
            ],
        )
        self.assertEqual(
            application.processed.get(command_id)["status"],
            "FAILED",
        )

    def test_duplicate_manual_completion_publishes_once(self):
        command_id = "manual-feed-001"
        completed = {
            "commandId": command_id,
            "source": "MANUAL",
            "event": "COMPLETED",
            "dryRun": False,
            "reason": None,
        }
        application = self.application_with_events(
            [dict(completed), dict(completed)],
            [pending(command_id, "MANUAL")],
        )

        application._process_feeder_events()

        self.assert_single_result(
            application,
            {"commandId": command_id, "success": True},
        )
        self.assertEqual(
            application.processed.get(command_id)["status"],
            "SUCCESS",
        )


if __name__ == "__main__":
    unittest.main()
