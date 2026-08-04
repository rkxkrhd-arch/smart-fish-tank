"""Fake-GPIO tests for the physical actuator adapter."""

import os
import runpy
import sys
import types
import unittest

import config
import device_controller as device_controller_module
from device_controller import DeviceController


class FakePin:
    OUT = 1
    instances = {}

    def __init__(self, number, mode, value=None):
        self.number = number
        self.mode = mode
        self.level = value
        self.writes = [value]
        self.__class__.instances[number] = self

    def value(self, value=None):
        if value is None:
            return self.level
        self.level = value
        self.writes.append(value)
        return value


class DeviceControllerTest(unittest.TestCase):
    def setUp(self):
        FakePin.instances = {}
        self.original_ticks_ms = device_controller_module._ticks_ms

    def tearDown(self):
        device_controller_module._ticks_ms = self.original_ticks_ms

    def make_controller(self, max_run_ms=None):
        return DeviceController(
            dry_run=False,
            pins={
                "cooler": config.PIN_COOLER,
                "air": config.PIN_AIR,
                "waterPump": config.PIN_WATER_PUMP,
            },
            active_high=config.DEVICE_OUTPUT_ACTIVE_HIGH,
            enabled=config.DEVICE_ENABLED,
            water_pump_max_run_ms=max_run_ms,
            pin_factory=FakePin,
        )

    def test_final_pin_map_and_independent_dry_run_settings(self):
        self.assertEqual(config.PIN_WATER_PUMP, 12)
        self.assertEqual(config.PIN_AIR, 15)
        self.assertEqual(config.PIN_COOLER, 3)
        self.assertEqual(
            config.DEVICE_ENABLED,
            {"cooler": True, "air": True, "waterPump": True},
        )
        self.assertEqual(
            config.DEVICE_OUTPUT_ACTIVE_HIGH,
            {"cooler": True, "air": True, "waterPump": True},
        )
        self.assertIs(config.DEVICE_DRY_RUN, False)
        self.assertIs(config.FEEDER_DRY_RUN, False)
        self.assertIsNone(config.WATER_PUMP_MAX_RUN_MS)
        self.assertEqual(
            config.WATER_LEVEL_SAFETY_CHECK_INTERVAL_MS,
            200,
        )

    def test_boot_initializes_every_active_high_output_off(self):
        controller = self.make_controller()
        self.assertEqual(
            set(FakePin.instances),
            {3, 12, 15},
        )
        self.assertEqual(controller.state(), {
            "cooler": False,
            "air": False,
            "waterPump": False,
        })
        for pin in FakePin.instances.values():
            self.assertEqual(pin.level, 0)

    def test_boot_file_sets_outputs_off_before_main(self):
        previous_machine = sys.modules.get("machine")
        sys.modules["machine"] = types.SimpleNamespace(Pin=FakePin)
        try:
            runpy.run_path(
                os.path.join(
                    os.path.dirname(os.path.dirname(__file__)),
                    "boot.py",
                )
            )
        finally:
            if previous_machine is None:
                sys.modules.pop("machine", None)
            else:
                sys.modules["machine"] = previous_machine

        self.assertEqual(set(FakePin.instances), {3, 12, 15})
        self.assertTrue(
            all(pin.level == 0 for pin in FakePin.instances.values())
        )

    def test_apply_changes_only_real_state_and_shutdown_turns_all_off(self):
        controller = self.make_controller()
        desired = {
            "cooler": True,
            "air": True,
            "waterPump": True,
        }
        changes = controller.apply(desired)
        self.assertEqual(len(changes), 3)
        self.assertTrue(all(change["applied"] for change in changes))
        self.assertTrue(all(pin.level == 1 for pin in FakePin.instances.values()))
        self.assertEqual(controller.apply(desired), [])

        changes = controller.shutdown()
        self.assertEqual(len(changes), 3)
        self.assertTrue(all(pin.level == 0 for pin in FakePin.instances.values()))
        self.assertEqual(controller.state(), {
            "cooler": False,
            "air": False,
            "waterPump": False,
        })

    def test_gpio_failure_is_safed_off_and_not_retried_each_loop(self):
        controller = self.make_controller()
        pin = FakePin.instances[config.PIN_COOLER]
        original_value = pin.value

        def fail_active(value=None):
            if value == 1:
                raise OSError("simulated GPIO failure")
            return original_value(value)

        pin.value = fail_active
        changes = controller.apply({"cooler": True})

        self.assertEqual(len(changes), 1)
        self.assertTrue(changes[0]["failSafe"])
        self.assertFalse(changes[0]["state"])
        self.assertFalse(controller.available["cooler"])
        self.assertEqual(controller.apply({"cooler": True}), [])

    def test_water_pump_timeout_latches_until_level_request_clears(self):
        now = [0]
        device_controller_module._ticks_ms = lambda: now[0]
        controller = self.make_controller(max_run_ms=10_000)
        controller.apply({"waterPump": True})
        self.assertTrue(controller.state()["waterPump"])

        now[0] = 10_000
        changes = controller.tick({"waterPump": True})
        self.assertFalse(controller.state()["waterPump"])
        self.assertTrue(controller.water_pump_timeout_latched)
        self.assertTrue(any(change["timeout"] for change in changes))

        controller.apply({"waterPump": True})
        self.assertFalse(controller.state()["waterPump"])
        controller.apply({"waterPump": False})
        self.assertFalse(controller.water_pump_timeout_latched)
        controller.apply({"waterPump": True})
        self.assertTrue(controller.state()["waterPump"])

    def test_water_pump_without_limit_runs_until_request_clears(self):
        now = [0]
        device_controller_module._ticks_ms = lambda: now[0]
        controller = self.make_controller(max_run_ms=None)
        controller.apply({"waterPump": True})

        now[0] = 120_000
        self.assertEqual(controller.tick({"waterPump": True}), [])
        self.assertTrue(controller.state()["waterPump"])
        self.assertFalse(controller.water_pump_timeout_latched)

        changes = controller.apply({"waterPump": False})
        self.assertEqual(len(changes), 1)
        self.assertFalse(controller.state()["waterPump"])


if __name__ == "__main__":
    unittest.main()
