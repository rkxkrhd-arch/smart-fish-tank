"""Non-blocking PCA9685 feeder controller with an explicit DRY RUN."""

import time

import config


def command_result_payload(command_id, success, reason=None):
    payload = {
        "commandId": str(command_id or ""),
        "success": bool(success),
    }
    if not success and reason:
        payload["reason"] = str(reason)
    return payload


def parse_command_action(payload):
    """Require an explicit, supported action for every remote command."""

    if not isinstance(payload, dict):
        return None, "INVALID_COMMAND"
    action = str(payload.get("action", "")).strip().upper()
    if not action:
        return None, "ACTION_REQUIRED"
    if action in ("FEED", "START"):
        return "FEED", None
    if action == "STOP":
        return "STOP", None
    return None, "UNKNOWN_ACTION"


def _ticks_ms():
    function = getattr(time, "ticks_ms", None)
    if function:
        return function()
    return int(time.monotonic() * 1000)


def _ticks_add(value, delta):
    function = getattr(time, "ticks_add", None)
    if function:
        return function(value, delta)
    return int(value + delta)


def _ticks_diff(newer, older):
    function = getattr(time, "ticks_diff", None)
    if function:
        return function(newer, older)
    return int(newer - older)


def _sleep_ms(milliseconds):
    function = getattr(time, "sleep_ms", None)
    if function:
        function(milliseconds)
    else:
        time.sleep(float(milliseconds) / 1000.0)


class FeederController:
    def __init__(self, pca9685, enabled=True, dry_run=True):
        self.pca = pca9685
        self.enabled = bool(enabled)
        self.dry_run = bool(dry_run)
        self.phase = "IDLE"
        self.deadline_ms = None
        self.metadata = None
        self.events = []
        self.last_error = None
        self.interlock_reason = None

        # Put the physical feeder in its calibrated closed position at boot.
        # Release PWM after the servo has had enough time to reach 140 degrees
        # so it does not keep drawing holding current while idle. In DRY RUN,
        # PCA is intentionally omitted so no I2C or PWM operation can occur.
        if self.pca is not None and not self.dry_run:
            try:
                self.pca.servo_angle(
                    config.FEEDER_CHANNEL,
                    config.FEEDER_IDLE_ANGLE,
                    config.FEEDER_MIN_US,
                    config.FEEDER_MAX_US,
                )
                _sleep_ms(config.FEEDER_RETURN_SETTLE_MS)
                self.pca.channel_off(config.FEEDER_CHANNEL)
            except Exception as error:
                self.last_error = str(error)

    @property
    def busy(self):
        return self.phase != "IDLE"

    def _log_phase(self, phase, reason=None):
        if not self.dry_run:
            return
        fields = [
            "[DRY RUN]",
            "feeder",
            "phase=%s" % phase,
        ]
        command_id = (self.metadata or {}).get("commandId")
        if command_id:
            fields.append("commandId=%s" % command_id)
        if reason:
            fields.append("reason=%s" % reason)
        print(" ".join(fields))

    def _emit(self, event, reason=None):
        value = dict(self.metadata or {})
        value.update(
            {
                "device": "feeder",
                "event": event,
                "reason": reason,
                "dryRun": self.dry_run,
                "simulated": self.dry_run,
            }
        )
        self.events.append(value)

    def set_interlock(self, reason):
        reason = str(reason) if reason else None
        if reason == self.interlock_reason:
            return False
        self.interlock_reason = reason
        if reason and self.busy:
            self.stop(reason)
        self.events.append(
            {
                "device": "feeder",
                "event": (
                    "INTERLOCKED"
                    if reason
                    else "INTERLOCK_CLEARED"
                ),
                "reason": reason,
                "dryRun": self.dry_run,
                "simulated": self.dry_run,
            }
        )
        return True

    def start(self, duration_ms, metadata, now_ms=None):
        if not self.enabled:
            return False, "FEEDER_DISABLED"
        if self.interlock_reason:
            return (
                False,
                "FEEDER_INTERLOCKED:%s" % self.interlock_reason,
            )
        if not self.dry_run and self.pca is None:
            return False, "PCA9685_NOT_FOUND"
        if self.busy:
            return False, "FEEDER_BUSY"

        duration_ms = int(duration_ms)
        if (
            duration_ms < config.FEEDER_MIN_DURATION_MS
            or duration_ms > config.FEEDER_MAX_DURATION_MS
        ):
            return False, "INVALID_DURATION"

        self.metadata = dict(metadata or {})
        if now_ms is None:
            now_ms = _ticks_ms()
        try:
            if not self.dry_run:
                self.pca.servo_angle(
                    config.FEEDER_CHANNEL,
                    config.FEEDER_ACTIVE_ANGLE,
                    config.FEEDER_MIN_US,
                    config.FEEDER_MAX_US,
                )
            self.phase = "FEEDING"
            self.deadline_ms = _ticks_add(now_ms, duration_ms)
            self.last_error = None
            self._log_phase("FEEDING")
            self._emit("STARTED")
            return True, "STARTED"
        except Exception as error:
            self.last_error = str(error)
            self.phase = "IDLE"
            self.deadline_ms = None
            self._emit("FAILED", "SERVO_START_FAILED")
            self.metadata = None
            return False, "SERVO_START_FAILED"

    def tick(self, now_ms=None):
        if self.phase == "IDLE" or self.deadline_ms is None:
            return
        if now_ms is None:
            now_ms = _ticks_ms()
        if _ticks_diff(now_ms, self.deadline_ms) < 0:
            return

        if self.phase == "FEEDING":
            try:
                if not self.dry_run:
                    self.pca.servo_angle(
                        config.FEEDER_CHANNEL,
                        config.FEEDER_IDLE_ANGLE,
                        config.FEEDER_MIN_US,
                        config.FEEDER_MAX_US,
                    )
                self.phase = "RETURNING"
                self.deadline_ms = _ticks_add(
                    now_ms,
                    config.FEEDER_RETURN_SETTLE_MS,
                )
                self._log_phase("RETURNING")
            except Exception as error:
                self.last_error = str(error)
                self._emit("FAILED", "SERVO_RETURN_FAILED")
                self.phase = "IDLE"
                self.deadline_ms = None
                self.metadata = None
            return

        if self.phase == "RETURNING":
            try:
                if not self.dry_run:
                    self.pca.channel_off(config.FEEDER_CHANNEL)
            except Exception as error:
                self.last_error = str(error)
            self._log_phase("IDLE")
            self._emit("COMPLETED")
            self.phase = "IDLE"
            self.deadline_ms = None
            self.metadata = None

    def stop(self, reason="REMOTE_STOP"):
        if self.phase == "IDLE":
            return False
        stop_succeeded = True
        event_reason = reason
        try:
            if self.pca is not None and not self.dry_run:
                self.pca.servo_angle(
                    config.FEEDER_CHANNEL,
                    config.FEEDER_IDLE_ANGLE,
                    config.FEEDER_MIN_US,
                    config.FEEDER_MAX_US,
                )
                _sleep_ms(200)
                self.pca.channel_off(config.FEEDER_CHANNEL)
            self.last_error = None
        except Exception as error:
            self.last_error = str(error)
            stop_succeeded = False
            event_reason = "SERVO_STOP_FAILED"
        self._log_phase("IDLE", event_reason)
        # Stopping an in-progress FEED means that original FEED did not
        # complete, even when the separate STOP command succeeded.
        self._emit("FAILED", event_reason)
        self.phase = "IDLE"
        self.deadline_ms = None
        self.metadata = None
        return stop_succeeded

    def drain_events(self):
        events = self.events
        self.events = []
        return events
