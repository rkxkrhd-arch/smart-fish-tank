"""Host-side checks for the Pico DRY RUN integration contract."""

import contextlib
import io
import os
import tempfile
import unittest

import config
import mqtt_client
import topics
from auto_control_runtime import AutoControlRuntime
from control_config import ControlConfig
from device_controller import DeviceController
from feeder import FeederController
from storage import atomic_write_json, read_json


class DryRunIntegrationTest(unittest.TestCase):
    def test_output_guards_are_independent(self):
        self.assertIs(config.DEVICE_DRY_RUN, False)
        self.assertIs(config.FEEDER_DRY_RUN, True)

    def test_all_supported_auto_control_defaults_are_enabled(self):
        settings = ControlConfig(path="")
        self.assertEqual(
            settings.snapshot(),
            {
                "temperature": True,
                "ph": True,
                "ammonia": True,
                "waterLevel": True,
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
