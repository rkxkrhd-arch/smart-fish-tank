"""Fail-safe GPIO actuator adapter with DRY_RUN and pump timeout."""

import time


def _ticks_ms():
    function = getattr(time, "ticks_ms", None)
    if function:
        return function()
    return int(time.monotonic() * 1000)


def _ticks_diff(newer, older):
    function = getattr(time, "ticks_diff", None)
    if function:
        return function(newer, older)
    return int(newer - older)


class DeviceController:
    """Apply final device decisions without allowing GPIO errors to escape."""

    DEVICES = ("cooler", "air", "waterPump")

    def __init__(
        self,
        dry_run=True,
        pins=None,
        active_high=None,
        enabled=None,
        water_pump_max_run_ms=None,
        pin_factory=None,
    ):
        self.dry_run = bool(dry_run)
        self.pin_numbers = pins or {
            "cooler": 3,
            "air": 15,
            "waterPump": 12,
        }
        self.active_high = active_high or {
            "cooler": True,
            "air": True,
            "waterPump": True,
        }
        self.enabled = enabled or {
            "cooler": True,
            "air": True,
            "waterPump": True,
        }
        for device in self.DEVICES:
            enabled_value = self.enabled.get(device)
            if enabled_value is not True and enabled_value is not False:
                raise ValueError("%s enabled flag must be boolean" % device)
        self.pin_factory = pin_factory
        if water_pump_max_run_ms is None:
            self.water_pump_max_run_ms = None
        else:
            parsed_max_run_ms = int(water_pump_max_run_ms)
            self.water_pump_max_run_ms = (
                parsed_max_run_ms if parsed_max_run_ms > 0 else None
            )
        self.states = {
            "cooler": False,
            "air": False,
            "waterPump": False,
        }
        self.available = {
            "cooler": False,
            "air": False,
            "waterPump": False,
        }
        self.errors = {
            "cooler": None,
            "air": None,
            "waterPump": None,
        }
        self.pins = {}
        self.water_pump_started_ms = None
        self.water_pump_timeout_latched = False
        if not self.dry_run:
            self._initialize_gpio()

    def _levels(self, device):
        active_high = self.active_high.get(device)
        if active_high is not True and active_high is not False:
            raise ValueError("%s polarity must be boolean" % device)
        active = 1 if active_high else 0
        return active, 0 if active else 1

    def _record_error(self, device, code, error):
        message = "%s:%s" % (code, error)
        self.errors[device] = message
        print("[ERROR] actuator_gpio device=%s error=%s" % (device, message))
        return message

    def _initialize_gpio(self):
        Pin = self.pin_factory
        if Pin is None:
            from machine import Pin

        for device in self.DEVICES:
            if not self.enabled.get(device):
                self.states[device] = False
                self.available[device] = False
                self.errors[device] = None
                continue
            try:
                _, inactive = self._levels(device)
                pin_number = int(self.pin_numbers[device])
                self.pins[device] = Pin(
                    pin_number,
                    Pin.OUT,
                    value=inactive,
                )
                self.available[device] = True
                self.states[device] = False
                self.errors[device] = None
            except Exception as error:
                self.pins.pop(device, None)
                self.available[device] = False
                self.states[device] = None
                self._record_error(device, "GPIO_INIT_FAILED", error)

    def _write_gpio(self, device, enabled):
        if self.dry_run:
            print(
                "[DRY RUN] %s -> %s"
                % (device, "ON" if enabled else "OFF")
            )
            return {
                "applied": False,
                "state": bool(enabled),
                "simulated": True,
                "failSafe": False,
                "error": None,
            }

        if not self.available.get(device) or device not in self.pins:
            error = self.errors.get(device) or "GPIO_NOT_AVAILABLE"
            return {
                "applied": False,
                "state": self.states.get(device),
                "simulated": False,
                "failSafe": False,
                "error": error,
            }

        try:
            active, inactive = self._levels(device)
            self.pins[device].value(active if enabled else inactive)
            self.errors[device] = None
            return {
                "applied": True,
                "state": bool(enabled),
                "simulated": False,
                "failSafe": False,
                "error": None,
            }
        except Exception as error:
            primary_error = self._record_error(
                device,
                "GPIO_WRITE_FAILED",
                error,
            )

        # A failed write may leave a load energized. Try the inactive level
        # immediately and report only the state that was actually applied.
        # Latch the channel unavailable even when safe-OFF succeeds so a
        # persistent GPIO fault cannot be retried and logged every main loop.
        try:
            _, inactive = self._levels(device)
            self.pins[device].value(inactive)
            self.available[device] = False
            return {
                "applied": True,
                "state": False,
                "simulated": False,
                "failSafe": True,
                "error": primary_error,
            }
        except Exception as off_error:
            final_error = self._record_error(
                device,
                "GPIO_SAFE_OFF_FAILED",
                off_error,
            )
            self.available[device] = False
            return {
                "applied": False,
                "state": None,
                "simulated": False,
                "failSafe": True,
                "error": "%s;%s" % (primary_error, final_error),
            }

    def _change_state(
        self,
        device,
        enabled,
        timeout=False,
        force=False,
    ):
        enabled = bool(enabled)
        if not self.enabled.get(device):
            self.states[device] = False
            return None
        if not force and self.states.get(device) is enabled:
            return None

        result = self._write_gpio(device, enabled)
        actual_state = result["state"]
        if result["simulated"] or result["applied"]:
            self.states[device] = actual_state
        elif actual_state is None:
            self.states[device] = None

        if device == "waterPump":
            if actual_state is True:
                self.water_pump_started_ms = _ticks_ms()
            elif actual_state is False:
                self.water_pump_started_ms = None
                if not timeout:
                    self.water_pump_timeout_latched = False

        change = {
            "device": device,
            "requestedState": enabled,
            "state": actual_state,
            "applied": bool(result["applied"]),
            "simulated": bool(result["simulated"]),
            "failSafe": bool(result["failSafe"]),
            "timeout": bool(timeout),
            "error": result["error"],
        }
        if result["applied"]:
            print(
                "[INFO] actuator_state_changed device=%s pin=GP%d state=%s timeout=%s"
                % (
                    device,
                    int(self.pin_numbers[device]),
                    "ON" if actual_state else "OFF",
                    bool(timeout),
                )
            )
        return change

    def apply(self, desired):
        desired = desired or {}
        changes = []
        for device in self.DEVICES:
            if (
                not self.dry_run
                and not self.available.get(device)
            ):
                continue
            target = bool(
                self.enabled.get(device)
                and desired.get(device, False)
            )
            if device == "waterPump":
                if not target:
                    self.water_pump_timeout_latched = False
                elif self.water_pump_timeout_latched:
                    target = False
            change = self._change_state(device, target)
            if change:
                changes.append(change)
        return changes

    def tick(self, desired=None):
        """Apply an optional refill-pump runtime safety limit."""

        changes = []
        if (
            self.states["waterPump"] is True
            and self.water_pump_started_ms is not None
            and self.water_pump_max_run_ms is not None
            and _ticks_diff(_ticks_ms(), self.water_pump_started_ms)
            >= self.water_pump_max_run_ms
        ):
            self.water_pump_timeout_latched = True
            change = self._change_state(
                "waterPump",
                False,
                timeout=True,
                force=True,
            )
            if change:
                changes.append(change)

        if desired is not None:
            changes.extend(self.apply(desired))
        return changes

    def state(self):
        return dict(self.states)

    def health(self):
        return {
            "dryRun": self.dry_run,
            "enabled": dict(self.enabled),
            "available": dict(self.available),
            "errors": dict(self.errors),
        }

    def shutdown(self):
        changes = []
        for device in self.DEVICES:
            change = self._change_state(
                device,
                False,
                force=not self.dry_run,
            )
            if change:
                changes.append(change)
        return changes
