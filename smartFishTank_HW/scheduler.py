"""Persistent local feeder scheduler using Asia/Seoul time.

Days of week use ISO numbering: 1=Monday, ..., 7=Sunday.
"""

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
            for item in raw_schedules:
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
        schedule_id = str(item.get("scheduleId", "")).strip()
        if not schedule_id:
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

        raw_days = item.get(
            "daysOfWeek",
            [1, 2, 3, 4, 5, 6, 7],
        )
        if not isinstance(raw_days, list):
            return None
        days = []
        for raw_day in raw_days:
            day = int(raw_day)
            if not (1 <= day <= 7):
                return None
            if day not in days:
                days.append(day)

        duration_ms = item.get("durationMs")
        target_grams = item.get(
            "targetGrams",
            item.get("amountGrams"),
        )
        if duration_ms is None and target_grams is None:
            return None

        return {
            "scheduleId": schedule_id,
            "enabled": bool(item.get("enabled", True)),
            "hour": hour,
            "minute": minute,
            "daysOfWeek": days,
            "durationMs": duration_ms,
            "targetGrams": target_grams,
        }

    def update(self, payload):
        if not isinstance(payload, dict):
            raise ValueError("schedule config must be a JSON object")
        version = int(payload.get("configVersion", 0))
        if version <= 0:
            raise ValueError(
                "configVersion must be a positive integer"
            )
        if version <= self.version:
            return False, "STALE_CONFIG_VERSION"

        raw_schedules = payload.get("schedules", [])
        if not isinstance(raw_schedules, list):
            raise ValueError("schedules must be an array")

        normalized = []
        for item in raw_schedules:
            value = self._normalize(item)
            if value is None:
                raise ValueError("invalid feeder schedule")
            normalized.append(value)

        self.version = version
        self.schedules = normalized
        valid_ids = [
            item["scheduleId"]
            for item in normalized
        ]
        self.last_run = {
            key: value
            for key, value in self.last_run.items()
            if key in valid_ids
        }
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

    def enabled_count(self):
        return sum(
            1
            for item in self.schedules
            if item.get("enabled")
        )

    def tick(self, callback):
        if not is_time_valid():
            return
        current = local_time_tuple()
        year, month, day = current[0], current[1], current[2]
        hour, minute = current[3], current[4]
        iso_weekday = int(current[6]) + 1
        minute_key = "%04d-%02d-%02dT%02d:%02d" % (
            year,
            month,
            day,
            hour,
            minute,
        )

        changed = False
        for item in self.schedules:
            if not item.get("enabled"):
                continue
            if iso_weekday not in item.get("daysOfWeek", []):
                continue
            if item["hour"] != hour or item["minute"] != minute:
                continue
            schedule_id = item["scheduleId"]
            if self.last_run.get(schedule_id) == minute_key:
                continue

            command_id = "schedule:%s:%s" % (
                schedule_id,
                minute_key,
            )
            if callback(item, command_id):
                self.last_run[schedule_id] = minute_key
                changed = True

        if changed:
            atomic_write_json(
                config.SCHEDULER_STATE_FILE,
                self.last_run,
            )
