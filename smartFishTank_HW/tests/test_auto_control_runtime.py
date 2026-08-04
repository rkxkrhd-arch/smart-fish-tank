"""Host-side policy and runtime tests for automatic control."""

import unittest

import config
import topics
from auto_control_runtime import AutoControlRuntime
from device_controller import DeviceController


ALL_CONTROL_ENABLED = {
    "temperature": True,
    "ph": True,
    "ammonia": True,
    "waterLevel": True,
    "feeder": True,
}


class FakePhysicalController:
    DEVICES = ("cooler", "air", "waterPump")

    def __init__(self):
        self.dry_run = False
        self.states = {device: False for device in self.DEVICES}

    def apply(self, desired):
        changes = []
        for device in self.DEVICES:
            target = bool((desired or {}).get(device, False))
            if self.states[device] == target:
                continue
            self.states[device] = target
            changes.append({
                "device": device,
                "state": target,
                "applied": True,
            })
        return changes

    def tick(self, desired=None):
        return self.apply(desired) if desired is not None else []

    def state(self):
        return dict(self.states)

    def health(self):
        return {
            "available": {device: True for device in self.DEVICES},
            "errors": {device: None for device in self.DEVICES},
        }

    def shutdown(self):
        return self.apply({})


def _payload(
    temperature=None,
    ph=None,
    ammonia=None,
    tank_normal=None,
    tank_abnormal=None,
    freshwater_available=True,
):
    return {
        "temperature": temperature,
        "ph": ph,
        "ammonia": ammonia,
        "waterLevel": {
            "tankNormal": tank_normal,
            "tankAbnormal": tank_abnormal,
            "freshwaterAvailable": freshwater_available,
        },
    }


class AutoControlRuntimeTest(unittest.TestCase):
    def make_runtime(self, defaults=None, stale_ms=None):
        controller = DeviceController(dry_run=True)
        runtime = AutoControlRuntime(
            publish_json=lambda *args, **kwargs: True,
            controller=controller,
            config_path="",
            config_defaults=defaults or ALL_CONTROL_ENABLED,
            sensor_stale_ms=stale_ms,
        )
        return runtime, controller

    def test_temperature_confirmation_and_hysteresis(self):
        runtime, _controller = self.make_runtime()
        hot = _payload(temperature=27.0)
        for index in range(2):
            decision = runtime.evaluate_compact(hot, index * 5_000)
            self.assertFalse(decision["cooler"])
        decision = runtime.evaluate_compact(hot, 10_000)
        self.assertTrue(decision["cooler"])

        decision = runtime.evaluate_compact(
            _payload(temperature=26.6),
            15_000,
        )
        self.assertTrue(decision["cooler"])

        recovered = _payload(temperature=26.5)
        for index in range(2):
            decision = runtime.evaluate_compact(
                recovered,
                20_000 + index * 5_000,
            )
            self.assertTrue(decision["cooler"])
        decision = runtime.evaluate_compact(recovered, 30_000)
        self.assertFalse(decision["cooler"])

    def test_invalid_temperature_immediately_removes_request(self):
        runtime, _controller = self.make_runtime()
        for index in range(3):
            runtime.evaluate_compact(
                _payload(temperature=28.0),
                index * 5_000,
            )
        self.assertTrue(runtime.last_decision["cooler"])
        decision = runtime.evaluate_compact(_payload(), 15_000)
        self.assertFalse(decision["cooler"])

    def test_ph_low_and_recovery_need_three_samples(self):
        runtime, _controller = self.make_runtime()
        low = _payload(ph=7.9)
        for index in range(2):
            decision = runtime.evaluate_compact(low, index * 5_000)
            self.assertFalse(decision["air"])
        self.assertTrue(runtime.evaluate_compact(low, 10_000)["air"])

        normal = _payload(ph=8.1)
        for index in range(2):
            decision = runtime.evaluate_compact(
                normal,
                15_000 + index * 5_000,
            )
            self.assertTrue(decision["air"])
        self.assertFalse(
            runtime.evaluate_compact(normal, 25_000)["air"]
        )

    def test_high_ph_never_creates_air_request(self):
        runtime, _controller = self.make_runtime()
        for index in range(4):
            decision = runtime.evaluate_compact(
                _payload(ph=8.6),
                index * 5_000,
            )
            self.assertFalse(decision["air"])
        self.assertFalse(runtime.engine.requests["air"]["ph"])

    def test_invalid_ph_immediately_removes_only_ph_request(self):
        runtime, _controller = self.make_runtime()
        for index in range(3):
            runtime.evaluate_compact(
                _payload(ph=7.7),
                index * 5_000,
            )
        runtime.evaluate_compact(
            _payload(ph=7.7, ammonia="ALERT"),
            15_000,
        )
        decision = runtime.evaluate_compact(
            _payload(ammonia="ALERT"),
            20_000,
        )
        self.assertFalse(runtime.engine.requests["air"]["ph"])
        self.assertTrue(runtime.engine.requests["air"]["ammonia"])
        self.assertTrue(decision["air"])

    def test_ammonia_safe_release_and_shared_air_or(self):
        runtime, _controller = self.make_runtime()
        decision = runtime.evaluate_compact(
            _payload(ph=8.2, ammonia="ALERT"),
            0,
        )
        self.assertTrue(decision["air"])

        safe_started = 1_000
        decision = runtime.evaluate_compact(
            _payload(ph=8.2, ammonia="SAFE"),
            safe_started,
        )
        self.assertTrue(decision["air"])
        decision = runtime.evaluate_compact(
            _payload(ph=8.2, ammonia="SAFE"),
            safe_started + config.AMMONIA_SAFE_RELEASE_MS - 1,
        )
        self.assertTrue(decision["air"])
        decision = runtime.evaluate_compact(
            _payload(ph=8.2, ammonia="SAFE"),
            safe_started + config.AMMONIA_SAFE_RELEASE_MS,
        )
        self.assertFalse(decision["air"])

    def test_disabling_ph_clears_only_ph_request(self):
        runtime, _controller = self.make_runtime()
        for index in range(3):
            runtime.evaluate_compact(
                _payload(ph=7.8, ammonia="ALERT"),
                index * 5_000,
            )
        self.assertTrue(runtime.engine.requests["air"]["ph"])
        self.assertTrue(runtime.engine.requests["air"]["ammonia"])

        runtime.apply_config({"ph": False})
        self.assertFalse(runtime.engine.requests["air"]["ph"])
        self.assertTrue(runtime.engine.requests["air"]["ammonia"])
        self.assertTrue(runtime.last_decision["air"])

        runtime.apply_config({"ammonia": False})
        self.assertFalse(runtime.last_decision["air"])

    def test_disabling_every_policy_turns_every_device_off(self):
        runtime, controller = self.make_runtime()
        unsafe = _payload(
            temperature=27.2,
            ph=7.5,
            ammonia="ALERT",
            tank_normal=False,
            tank_abnormal=False,
        )
        for index in range(3):
            runtime.evaluate_compact(unsafe, index * 5_000)
        self.assertEqual(
            controller.state(),
            {"cooler": True, "air": True, "waterPump": True},
        )

        changed = runtime.apply_config(
            {
                "temperature": False,
                "ph": False,
                "ammonia": False,
                "waterLevel": False,
                "feeder": False,
            }
        )

        self.assertEqual(set(changed), set(ALL_CONTROL_ENABLED))
        self.assertEqual(
            controller.state(),
            {"cooler": False, "air": False, "waterPump": False},
        )
        self.assertTrue(runtime.can_feed())

    def test_stale_sensor_removes_request(self):
        runtime, controller = self.make_runtime(stale_ms=20_000)
        runtime.evaluate_compact(_payload(ammonia="ALERT"), 0)
        self.assertTrue(controller.state()["air"])

        runtime.tick(now_ms=19_999)
        self.assertTrue(controller.state()["air"])
        runtime.tick(now_ms=20_000)
        self.assertFalse(controller.state()["air"])
        self.assertIn("ammonia", runtime.stale_sensors)
        self.assertTrue(runtime.can_feed())

    def test_water_level_low_refill_and_normal_stop(self):
        runtime, _controller = self.make_runtime()
        low = _payload(tank_normal=False, tank_abnormal=False)
        self.assertFalse(
            runtime.evaluate_compact(low, 0)["waterPump"]
        )
        self.assertTrue(
            runtime.evaluate_compact(low, 5_000)["waterPump"]
        )

        normal = _payload(tank_normal=True, tank_abnormal=True)
        self.assertFalse(
            runtime.evaluate_compact(normal, 10_000)["waterPump"]
        )

        runtime.evaluate_compact(low, 15_000)
        self.assertTrue(
            runtime.evaluate_compact(low, 20_000)["waterPump"]
        )
        no_freshwater = _payload(
            tank_normal=False,
            tank_abnormal=False,
            freshwater_available=False,
        )
        self.assertFalse(
            runtime.evaluate_compact(no_freshwater, 25_000)[
                "waterPump"
            ]
        )

        runtime.evaluate_compact(low, 30_000)
        self.assertTrue(
            runtime.evaluate_compact(low, 35_000)["waterPump"]
        )
        inconsistent = _payload(
            tank_normal=False,
            tank_abnormal=True,
        )
        self.assertTrue(
            runtime.evaluate_compact(inconsistent, 40_000)[
                "waterPump"
            ]
        )

        normal = _payload(
            tank_normal=True,
            tank_abnormal=True,
        )
        self.assertFalse(
            runtime.evaluate_compact(normal, 45_000)["waterPump"]
        )

    def test_fast_water_level_safety_only_stops_refill(self):
        runtime, controller = self.make_runtime()
        low = _payload(tank_normal=False, tank_abnormal=False)
        runtime.evaluate_compact(low, 0)
        runtime.evaluate_compact(low, 5_000)
        self.assertTrue(controller.state()["waterPump"])

        still_low = low["waterLevel"]
        decision = runtime.enforce_water_level_safety(
            still_low,
            now_ms=5_200,
        )
        self.assertTrue(decision["waterPump"])

        decision = runtime.enforce_water_level_safety(
            {
                "tankNormal": False,
                "tankAbnormal": True,
                "freshwaterAvailable": True,
            },
            now_ms=5_300,
        )
        self.assertTrue(decision["waterPump"])

        decision = runtime.enforce_water_level_safety(
            {
                "tankNormal": False,
                "tankAbnormal": True,
                "freshwaterAvailable": False,
            },
            now_ms=5_350,
        )
        self.assertFalse(decision["waterPump"])

        decision = runtime.enforce_water_level_safety(
            {
                "tankNormal": True,
                "tankAbnormal": False,
                "freshwaterAvailable": True,
            },
            now_ms=5_400,
        )
        self.assertFalse(decision["waterPump"])
        self.assertFalse(controller.state()["waterPump"])

        # The fast path must never start a pump on its own.
        decision = runtime.enforce_water_level_safety(
            still_low,
            now_ms=5_600,
        )
        self.assertFalse(decision["waterPump"])

    def test_device_control_config_maps_to_sensor_policies(self):
        defaults = {
            "temperature": False,
            "ph": False,
            "ammonia": False,
            "waterLevel": False,
            "feeder": False,
        }
        runtime, _controller = self.make_runtime(defaults=defaults)
        self.assertEqual(
            runtime.apply_config({"air": True}),
            ["ph", "ammonia"],
        )
        self.assertEqual(
            runtime.apply_config({"feeder": True}),
            ["feeder"],
        )
        self.assertEqual(
            runtime.config.snapshot(),
            {
                "temperature": False,
                "ph": True,
                "ammonia": True,
                "waterLevel": False,
                "feeder": True,
            },
        )
        with self.assertRaises(ValueError):
            runtime.apply_config({"cooler": 1})
        with self.assertRaises(ValueError):
            runtime.apply_config({"salinity": True})

    def test_physical_state_publish_is_qos1_retained_and_not_duplicated(self):
        published = []
        controller = FakePhysicalController()
        runtime = AutoControlRuntime(
            publish_json=lambda *args, **kwargs: (
                published.append((args, kwargs)) or True
            ),
            controller=controller,
            config_path="",
            config_defaults=ALL_CONTROL_ENABLED,
        )
        for index in range(3):
            runtime.evaluate_compact(
                _payload(temperature=27.0),
                index * 5_000,
            )
        self.assertEqual(len(published), 1)
        args, kwargs = published[0]
        self.assertEqual(args, (topics.DEVICE_COOLER, {"state": "ON"}))
        self.assertEqual(kwargs, {"qos": 1, "retain": True})

        runtime.evaluate_compact(_payload(temperature=27.0), 15_000)
        self.assertEqual(len(published), 1)

        runtime.publish_current_states()
        runtime.retry_pending_states(max_items=3)
        self.assertEqual(len(published), 4)
        self.assertEqual(
            {item[0][0] for item in published[1:]},
            {
                topics.DEVICE_COOLER,
                topics.DEVICE_AIR,
                topics.DEVICE_WATER_PUMP,
            },
        )

    def test_mqtt_publish_failure_does_not_stop_local_control(self):
        controller = FakePhysicalController()
        runtime = AutoControlRuntime(
            publish_json=lambda *args, **kwargs: False,
            controller=controller,
            config_path="",
            config_defaults=ALL_CONTROL_ENABLED,
        )
        for index in range(3):
            runtime.evaluate_compact(
                _payload(temperature=27.0),
                index * 5_000,
            )
        self.assertTrue(controller.state()["cooler"])
        self.assertIn("cooler", runtime.pending_publish)


if __name__ == "__main__":
    unittest.main()
