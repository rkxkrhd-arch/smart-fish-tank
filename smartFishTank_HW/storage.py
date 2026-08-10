"""Small bounded JSON persistence helpers for MicroPython."""

import os

try:
    import ujson as json
except ImportError:
    import json


def read_json(path, default):
    for candidate in (path, path + ".bak", path + ".tmp"):
        try:
            with open(candidate, "r") as handle:
                value = json.load(handle)
            if candidate != path:
                atomic_write_json(path, value)
            return value
        except Exception:
            pass
    return default


def atomic_write_json(path, value):
    temporary = path + ".tmp"
    backup = path + ".bak"
    with open(temporary, "w") as handle:
        json.dump(value, handle)
        try:
            handle.flush()
        except Exception:
            pass

    try:
        os.remove(backup)
    except OSError:
        pass
    moved_primary = False
    try:
        os.rename(path, backup)
        moved_primary = True
    except OSError:
        pass
    try:
        os.rename(temporary, path)
    except Exception:
        if moved_primary:
            try:
                os.rename(backup, path)
            except OSError:
                pass
        raise
    try:
        os.remove(backup)
    except OSError:
        pass


class ProcessedCommandStore:
    """Persist outcomes so QoS 1 duplicate commands are not re-run."""

    def __init__(self, path, limit=60):
        self.path = path
        self.limit = max(10, int(limit))
        value = read_json(path, [])
        self.items = (
            [item for item in value if isinstance(item, dict)]
            if isinstance(value, list)
            else []
        )

    def get(self, command_id):
        command_id = str(command_id or "")
        for item in reversed(self.items):
            if item.get("commandId") == command_id:
                return item
        return None

    def put(self, command_id, status, payload=None):
        command_id = str(command_id or "")
        if not command_id:
            return
        updated = [
            item
            for item in self.items
            if item.get("commandId") != command_id
        ]
        updated.append(
            {
                "commandId": command_id,
                "status": status,
                "payload": payload,
            }
        )
        if len(updated) > self.limit:
            updated = updated[-self.limit :]
        atomic_write_json(self.path, updated)
        self.items = updated


class CriticalOutbox:
    """Queue low-frequency feeder results while MQTT is unavailable."""

    def __init__(self, path, limit=50):
        self.path = path
        self.limit = max(10, int(limit))
        value = read_json(path, [])
        self.items = (
            [
                item
                for item in value
                if (
                    isinstance(item, dict)
                    and "topic" in item
                    and "payload" in item
                )
            ]
            if isinstance(value, list)
            else []
        )

    def enqueue(self, topic, payload, qos=1, retain=False):
        updated = list(self.items)
        updated.append(
            {
                "topic": topic,
                "payload": payload,
                "qos": int(qos),
                "retain": bool(retain),
            }
        )
        if len(updated) > self.limit:
            updated = updated[-self.limit :]
        atomic_write_json(self.path, updated)
        self.items = updated

    def flush(self, publisher, max_items=5):
        if not self.items:
            return 0
        remaining = list(self.items)
        sent = 0
        while remaining and sent < int(max_items):
            item = remaining[0]
            if not publisher(
                item["topic"],
                item["payload"],
                qos=item.get("qos", 1),
                retain=item.get("retain", False),
            ):
                break
            remaining.pop(0)
            sent += 1
        if sent:
            atomic_write_json(self.path, remaining)
            self.items = remaining
        return sent
