"""Host-side checks for the Pico DRY RUN integration contract."""

import contextlib
import io
import json
import os
import tempfile
import unittest

import config
import calibration
import mqtt_client
import storage
import topics
from auto_control_runtime import AutoControlRuntime
from control_config import ControlConfig
from device_controller import DeviceController
from feeder import (
    FeederController,
    command_result_payload,
    parse_command_action,
)
from scheduler import FeederScheduler
from storage import atomic_write_json, read_json


class DryRunIntegrationTest(unittest.TestCase):
    def test_output_guards_are_independent(self):
        self.assertIs(config.DEVICE_DRY_RUN, False)
        self.assertIs(config.FEEDER_DRY_RUN, False)

    def test_feeder_calibrated_angles_are_fixed(self):
        self.assertEqual(config.FEEDER_IDLE_ANGLE, 140)
        self.assertEqual(config.FEEDER_ACTIVE_ANGLE, 130)
        self.assertEqual(config.PCA9685_ADDRESS, 0x60)

    def test_network_wait_is_bounded_for_local_control(self):
        self.assertEqual(config.MQTT_SOCKET_TIMEOUT_SECONDS, 3)
        self.assertEqual(config.MQTT_QOS1_RETRY_LIMIT, 0)

    def test_all_supported_auto_control_defaults_are_enabled(self):
        settings = ControlConfig(path="")
        self.assertEqual(
            settings.snapshot(),
            {
                "temperature": True,
                "ph": True,
                "ammonia": True,
                "waterLevel": True,
                "feeder": True,
            },
        )

    def test_boot_defaults_ignore_previous_disabled_settings(self):
        with tempfile.TemporaryDirectory() as directory:
            path = os.path.join(directory, "control_config.json")
            with open(path, "w") as file:
                json.dump(
                    {
                        "autoControl": {
                            "temperature": False,
                            "ph": False,
                            "ammonia": False,
                            "waterLevel": False,
                            "feeder": False,
                        }
                    },
                    file,
                )

            settings = ControlConfig(
                path=path,
                load_saved=(
                    config.CONTROL_CONFIG_LOAD_SAVED_ON_BOOT
                ),
            )

            self.assertEqual(
                settings.snapshot(),
                {
                    "temperature": True,
                    "ph": True,
                    "ammonia": True,
                    "waterLevel": True,
                    "feeder": True,
                },
            )

    def test_device_config_payload_replaces_all_control_axes(self):
        settings = ControlConfig(path="")

        changed = settings.apply(
            {
                "water": False,
                "cooler": False,
                "air": False,
                "feeder": False,
            },
            persist=False,
        )

        self.assertEqual(
            set(changed),
            {
                "temperature",
                "ph",
                "ammonia",
                "waterLevel",
                "feeder",
            },
        )
        self.assertEqual(
            settings.snapshot(),
            {
                "temperature": False,
                "ph": False,
                "ammonia": False,
                "waterLevel": False,
                "feeder": False,
            },
        )

    def test_mqtt_debug_stage_logs_are_disabled(self):
        self.assertIs(config.MQTT_DEBUG_LOGS, False)
        output = io.StringIO()
        with contextlib.redirect_stdout(output):
            mqtt_client._stage_complete(
                "publish_write",
                mqtt_client._ticks_ms(),
                attempt=1,
            )
        self.assertEqual(output.getvalue(), "")

    def test_all_control_topics_are_subscribed(self):
        self.assertEqual(
            topics.CONTROL_SUBSCRIPTIONS,
            (
                (topics.CONTROL_CONFIG, 1),
                (topics.FEEDER_COMMAND, 1),
                (topics.FEEDER_SCHEDULE_CONFIG, 1),
            ),
        )
        self.assertFalse(hasattr(topics, "FEEDER_STATUS"))

    def test_feeder_result_payload_is_minimal(self):
        self.assertEqual(
            command_result_payload("feed-1", True),
            {
                "commandId": "feed-1",
                "success": True,
            },
        )

    def test_feeder_command_requires_explicit_action(self):
        self.assertEqual(
            parse_command_action({"commandId": "feed-1"}),
            (None, "ACTION_REQUIRED"),
        )
        self.assertEqual(
            parse_command_action({"action": "feed"}),
            ("FEED", None),
        )
        self.assertEqual(
            parse_command_action({"action": "stop"}),
            ("STOP", None),
        )
        self.assertEqual(
            parse_command_action({"action": "rotate"}),
            (None, "UNKNOWN_ACTION"),
        )
        self.assertEqual(
            command_result_payload(
                "feed-2",
                False,
                reason="FEEDER_BUSY",
            ),
            {
                "commandId": "feed-2",
                "success": False,
                "reason": "FEEDER_BUSY",
            },
        )

    def test_feeder_command_uses_stored_schedule_amount(self):
        scheduler = FeederScheduler.__new__(FeederScheduler)
        scheduler.version = 3
        scheduler.schedules = [
            {
                "hour": 8,
                "minute": 0,
                "durationMs": None,
                "targetGrams": 1.0,
            }
        ]

        schedule, reason = scheduler.resolve_command(
            {
                "commandId": "feed-1",
            }
        )

        self.assertIsNone(reason)
        self.assertEqual(schedule["targetGrams"], 1.0)
        self.assertIsNone(schedule["durationMs"])

    def test_feeder_command_rejects_amount_override(self):
        scheduler = FeederScheduler.__new__(FeederScheduler)
        scheduler.schedules = [
            {
                "durationMs": 1_000,
                "targetGrams": None,
            }
        ]

        for key in ("durationMs", "targetGrams", "amountGrams"):
            with self.subTest(key=key):
                schedule, reason = scheduler.resolve_command(
                    {
                        key: 999,
                    }
                )
                self.assertIsNone(schedule)
                self.assertEqual(
                    reason,
                    "FEEDER_AMOUNT_MUST_COME_FROM_SCHEDULE",
                )

    def test_feeder_command_requires_a_stored_schedule(self):
        scheduler = FeederScheduler.__new__(FeederScheduler)
        scheduler.schedules = []
        schedule, reason = scheduler.resolve_command({})
        self.assertIsNone(schedule)
        self.assertEqual(reason, "SCHEDULE_NOT_CONFIGURED")

        scheduler.schedules = [
            {
                "durationMs": 1_000,
                "targetGrams": None,
            }
        ]

        schedule, reason = scheduler.resolve_command({})
        self.assertIsNone(reason)
        self.assertEqual(schedule["durationMs"], 1_000)

    def test_disabling_auto_feeding_keeps_manual_amount(self):
        scheduler = FeederScheduler.__new__(FeederScheduler)
        scheduler.schedules = [
            {
                "hour": 8,
                "minute": 0,
                "durationMs": None,
                "targetGrams": 1.0,
            }
        ]
        callbacks = []

        scheduler.tick(
            lambda *args: callbacks.append(args),
            auto_enabled=False,
        )
        schedule, reason = scheduler.resolve_command(
            {"commandId": "manual-feed-1"}
        )

        self.assertEqual(callbacks, [])
        self.assertIsNone(reason)
        self.assertEqual(schedule["targetGrams"], 1.0)

    def test_feeder_schedule_config_rejects_multiple_entries(self):
        scheduler = FeederScheduler.__new__(FeederScheduler)
        scheduler.version = 0
        scheduler.schedules = []
        scheduler.last_run = {}
        schedule = {
            "time": "08:00",
            "targetGrams": 1.0,
        }

        with self.assertRaisesRegex(
            ValueError,
            "only one feeder schedule",
        ):
            scheduler.update(
                {
                    "configVersion": 1,
                    "schedules": [schedule, dict(schedule)],
                }
            )

    def test_feeder_schedule_rejects_ambiguous_or_unsafe_amounts(self):
        scheduler = FeederScheduler.__new__(FeederScheduler)
        invalid = (
            {
                "time": "08:00",
                "durationMs": 500,
                "targetGrams": 1.0,
            },
            {"time": "08:00", "targetGrams": 0},
            {"time": "08:00", "durationMs": 99},
            {
                "time": "08:00",
                "targetGrams": 1.0,
                "daysOfWeek": [1],
            },
            {
                "time": "08:00",
                "hour": 8,
                "targetGrams": 1.0,
            },
        )
        for item in invalid:
            with self.subTest(item=item):
                self.assertIsNone(scheduler._normalize(item))

        self.assertEqual(
            scheduler._normalize(
                {"time": "08:00", "targetGrams": 1.0}
            ),
            {
                "hour": 8,
                "minute": 0,
                "durationMs": None,
                "targetGrams": 1.0,
            },
        )

    def test_compact_telemetry_contract_is_unchanged(self):
        self.assertEqual(
            topics.TELEMETRY_FIELDS,
            (
                "sequence",
                "measuredAt",
                "temperature",
                "ph",
                "waterLevel",
                "ammonia",
            ),
        )
        self.assertNotIn("salinity", topics.TELEMETRY_FIELDS)

    def test_device_state_topics_match_backend_contract(self):
        self.assertEqual(
            topics.DEVICE_COOLER,
            "smartfishtank/e205/device/cooler",
        )
        self.assertEqual(
            topics.DEVICE_AIR,
            "smartfishtank/e205/device/air",
        )
        self.assertEqual(
            topics.DEVICE_WATER_PUMP,
            "smartfishtank/e205/device/water-pump",
        )

    def test_feeder_dry_run_completes_without_pca9685(self):
        feeder = FeederController(
            None,
            enabled=True,
            dry_run=True,
        )
        accepted, reason = feeder.start(
            config.FEEDER_MIN_DURATION_MS,
            {
                "commandId": "dry-run-1",
                "source": "TEST",
            },
            now_ms=1_000,
        )
        self.assertTrue(accepted)
        self.assertEqual(reason, "STARTED")
        self.assertEqual(feeder.phase, "FEEDING")

        feeder.tick(now_ms=1_099)
        self.assertEqual(feeder.phase, "FEEDING")
        feeder.tick(now_ms=1_100)
        self.assertEqual(feeder.phase, "RETURNING")
        feeder.tick(
            now_ms=1_100 + config.FEEDER_RETURN_SETTLE_MS
        )
        self.assertEqual(feeder.phase, "IDLE")

        events = feeder.drain_events()
        self.assertEqual(
            [event["event"] for event in events],
            ["STARTED", "COMPLETED"],
        )
        self.assertTrue(
            all(event["simulated"] for event in events)
        )

    def test_feeder_stop_reports_physical_servo_failure(self):
        class FakePCA:
            def __init__(self):
                self.fail = False

            def channel_off(self, _channel):
                return None

            def servo_angle(self, *_args):
                if self.fail:
                    raise OSError("servo write failed")

        pca = FakePCA()
        feeder = FeederController(pca, enabled=True, dry_run=False)
        accepted, _reason = feeder.start(
            config.FEEDER_MIN_DURATION_MS,
            {"commandId": "physical-feed"},
            now_ms=0,
        )
        self.assertTrue(accepted)
        pca.fail = True

        self.assertFalse(feeder.stop("REMOTE_STOP"))
        self.assertEqual(feeder.phase, "IDLE")
        self.assertEqual(
            feeder.drain_events()[-1]["reason"],
            "SERVO_STOP_FAILED",
        )

    def test_auto_control_decisions_lock_feeding(self):
        published = []
        controller = DeviceController(dry_run=True)
        runtime = AutoControlRuntime(
            publish_json=lambda *args, **kwargs: (
                published.append((args, kwargs)) or True
            ),
            controller=controller,
            config_path="",
        )
        runtime.apply_config(
            {
                "temperature": True,
                "ph": True,
                "ammonia": True,
                "waterLevel": True,
            }
        )
        payload = {
            "temperature": 27.2,
            "ph": 7.5,
            "ammonia": "ALERT",
            "waterLevel": {
                "tankNormal": False,
                "tankAbnormal": False,
                "freshwaterAvailable": True,
            },
        }
        decision = None
        for index in range(3):
            decision = runtime.evaluate_compact(
                payload,
                now_ms=index * 5_000,
            )

        self.assertEqual(
            decision,
            {
                "cooler": True,
                "air": True,
                "waterPump": True,
            },
        )
        self.assertEqual(controller.state(), decision)
        self.assertFalse(runtime.can_feed())
        self.assertIn("AMMONIA", runtime.feed_lock_codes())
        self.assertEqual(published, [])

        feeder = FeederController(
            None,
            enabled=True,
            dry_run=True,
        )
        feeder.set_interlock(runtime.feeder_interlock())
        accepted, reason = feeder.start(
            config.FEEDER_MIN_DURATION_MS,
            {"commandId": "blocked"},
            now_ms=0,
        )
        self.assertFalse(accepted)
        self.assertTrue(
            reason.startswith("FEEDER_INTERLOCKED:")
        )

    def test_state_file_recovers_from_backup(self):
        with tempfile.TemporaryDirectory() as directory:
            path = os.path.join(directory, "state.json")
            atomic_write_json(path, {"version": 1})
            os.replace(path, path + ".bak")
            self.assertEqual(
                read_json(path, {}),
                {"version": 1},
            )
            self.assertTrue(os.path.exists(path))

    def test_store_memory_changes_only_after_disk_write_succeeds(self):
        store = storage.ProcessedCommandStore.__new__(
            storage.ProcessedCommandStore
        )
        store.path = "unused.json"
        store.limit = 10
        store.items = []
        original_write = storage.atomic_write_json
        storage.atomic_write_json = lambda *_args, **_kwargs: (
            (_ for _ in ()).throw(OSError("disk full"))
        )
        try:
            with self.assertRaises(OSError):
                store.put("feed-1", "PENDING", {})
        finally:
            storage.atomic_write_json = original_write

        self.assertEqual(store.items, [])

    def test_calibration_file_recovers_from_atomic_backup(self):
        with tempfile.TemporaryDirectory() as directory:
            path = os.path.join(directory, "calibration.json")
            calibration.save_calibration(
                calibration.DEFAULT,
                path=path,
            )
            os.replace(path, path + ".bak")

            restored = calibration.load_calibration(path=path)

            self.assertFalse(restored["ph"]["calibrated"])
            self.assertIn("feeder", restored)
            self.assertTrue(os.path.exists(path))

    def test_ph_calibration_saves_actual_reference_values(self):
        with tempfile.TemporaryDirectory() as directory:
            path = os.path.join(directory, "calibration.json")

            saved = calibration.save_ph_calibration(
                1500.0,
                2000.0,
                path,
                neutral_ph=6.86,
                acid_ph=4.01,
            )

            self.assertTrue(saved["ph"]["calibrated"])
            self.assertEqual(saved["ph"]["neutralPh"], 6.86)
            self.assertEqual(saved["ph"]["acidPh"], 4.01)
            self.assertEqual(
                calibration.load_calibration(path)["ph"],
                saved["ph"],
            )

    def test_control_config_partial_update_is_persisted_atomically(self):
        with tempfile.TemporaryDirectory() as directory:
            path = os.path.join(directory, "control_config.json")
            settings = ControlConfig(
                path=path,
                defaults={
                    "temperature": False,
                    "ph": False,
                    "ammonia": False,
                    "waterLevel": False,
                    "feeder": False,
                },
            )
            self.assertEqual(settings.apply({"temperature": True}), [
                "temperature"
            ])
            self.assertFalse(os.path.exists(path + ".tmp"))
            self.assertFalse(os.path.exists(path + ".bak"))

            restored = ControlConfig(path=path)
            self.assertTrue(restored.is_enabled("temperature"))
            self.assertFalse(restored.is_enabled("ph"))


if __name__ == "__main__":
    unittest.main()
