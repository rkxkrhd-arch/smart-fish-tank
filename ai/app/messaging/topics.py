"""MQTT topic construction."""

from __future__ import annotations


def _validate_segment(value: str) -> str:
    segment = value.strip()
    if not segment:
        raise ValueError("MQTT topic segment cannot be empty")
    if any(character in segment for character in {"/", "+", "#"}):
        raise ValueError(f"Unsafe MQTT topic segment: {value!r}")
    return segment


def vision_topic(tank_key: str) -> str:
    return f"smartfishtank/{_validate_segment(tank_key)}/vision"


def heartbeat_topic(tank_key: str) -> str:
    return f"smartfishtank/{_validate_segment(tank_key)}/heartbeat"

