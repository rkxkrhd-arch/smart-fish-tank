"""Persistent single daily feeder schedule using Asia/Seoul time."""

import config
from storage import atomic_write_json, read_json
from time_utils import is_time_valid, local_time_tuple


class FeederScheduler:
    def __init__(self):
        self.version = 0
        self.schedules = []
        self.last_run = {}
        self.load()

    def load(self):
        saved = read_json(config.SCHEDULE_FILE, {})
        if isinstance(saved, dict):
            try:
                self.version = int(saved.get("configVersion", 0))
            except (TypeError, ValueError):
                self.version = 0
            self.schedules = []
            raw_schedules = saved.get("schedules", [])
            if not isinstance(raw_schedules, list):
                raw_schedules = []
            for item in raw_schedules[:1]:
                try:
                    normalized = self._normalize(item)
                except (TypeError, ValueError):
                    normalized = None
                if normalized:
                    self.schedules.append(normalized)
        state = read_json(config.SCHEDULER_STATE_FILE, {})
        self.last_run = state if isinstance(state, dict) else {}

    def _normalize(self, item):
        if not isinstance(item, dict):
            return None
        allowed_keys = {
            "time",
            "hour",
            "minute",
            "targetPellets",
        }
        if set(item) - allowed_keys:
            return None
        if "time" in item and (
            "hour" in item or "minute" in item
        ):
            return None
        if "time" in item:
            parts = str(item.get("time", "")).split(":")
            if len(parts) != 2:
                return None
            hour = int(parts[0])
            minute = int(parts[1])
        else:
            hour = int(item.get("hour", -1))
            minute = int(item.get("minute", -1))
        if not (0 <= hour <= 23 and 0 <= minute <= 59):
            return None

        target_pellets = item.get("targetPellets")
        if isinstance(target_pellets, bool) or target_pellets is None:
            return None
        try:
            parsed_pellets = int(target_pellets)
            if float(target_pellets) != float(parsed_pellets):
                return None
        except (TypeError, ValueError, OverflowError):
            return None
        if parsed_pellets <= 0:
            return None

        return {
            "hour": hour,
            "minute": minute,
            "targetPellets": parsed_pellets,
        }

    def update(self, payload, duration_resolver=None):
        if not isinstance(payload, dict):
            raise ValueError("schedule config must be a JSON object")
        unknown = set(payload) - {"configVersion", "schedules"}
        if unknown:
            raise ValueError(
                "unknown schedule config key: %s"
                % sorted(unknown)[0]
            )
        raw_version = payload.get("configVersion", 0)
        if isinstance(raw_version, bool):
            raise ValueError("configVersion must be a positive integer")
        version = int(raw_version)
        if float(raw_version) != float(version):
            raise ValueError("configVersion must be a positive integer")
        if version <= 0:
            raise ValueError(
                "configVersion must be a positive integer"
            )
        if version <= self.version:
            return False, "STALE_CONFIG_VERSION"

        raw_schedules = payload.get("schedules", [])
        if not isinstance(raw_schedules, list):
            raise ValueError("schedules must be an array")
        if len(raw_schedules) > 1:
            raise ValueError(
                "only one feeder schedule is supported"
            )

        normalized = []
        for item in raw_schedules:
            value = self._normalize(item)
            if value is None:
                raise ValueError("invalid feeder schedule")
            if duration_resolver is not None:
                # Validate targetPellets against the device-specific calibrated
                # rate before persisting a schedule that can never execute.
                duration_resolver(value)
            normalized.append(value)

        self.version = version
        self.schedules = normalized
        self.last_run = {}
        atomic_write_json(
            config.SCHEDULE_FILE,
            {
                "configVersion": self.version,
                "schedules": self.schedules,
            },
        )
        atomic_write_json(
            config.SCHEDULER_STATE_FILE,
            self.last_run,
        )
        return True, "APPLIED"

    def get_schedule(self):
        if not self.schedules:
            return None
        return dict(self.schedules[0])

    def resolve_command(self, payload):
        """Resolve a feed command through the single stored schedule."""
        if any(
            key in payload
            for key in (
                "durationMs",
                "targetGrams",
                "amountGrams",
                "targetPellets",
            )
        ):
            return None, "FEEDER_AMOUNT_MUST_COME_FROM_SCHEDULE"

        schedule = self.get_schedule()
        if schedule is None:
            return None, "SCHEDULE_NOT_CONFIGURED"
        return schedule, None

    def tick(self, callback, auto_enabled=True):
        if not auto_enabled:
            return
        if not is_time_valid():
            return
        current = local_time_tuple()
        year, month, day = current[0], current[1], current[2]
        hour, minute = current[3], current[4]
        minute_key = "%04d-%02d-%02dT%02d:%02d" % (
            year,
            month,
            day,
            hour,
            minute,
        )

        changed = False
        for item in self.schedules:
            if item["hour"] != hour or item["minute"] != minute:
                continue
            state_key = "schedule"
            if self.last_run.get(state_key) == minute_key:
                continue

            command_id = "sched-%d-%s" % (
                self.version,
                minute_key,
            )
            if callback(item, command_id):
                self.last_run[state_key] = minute_key
                changed = True

        if changed:
            atomic_write_json(
                config.SCHEDULER_STATE_FILE,
                self.last_run,
            )
