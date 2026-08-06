"""Calibrate the activity scale from normal-behavior JSONL records."""

from __future__ import annotations

import argparse
import json
import math
from dataclasses import dataclass
from pathlib import Path
from typing import Iterable


@dataclass(frozen=True)
class CalibrationResult:
    sample_count: int
    percentile: float
    percentile_speed: float
    target_activity_level: float
    speed_for_100: float


def percentile(values: Iterable[float], percentile_value: float) -> float:
    """Return a linearly interpolated percentile without extra dependencies."""
    samples = sorted(float(value) for value in values)
    if not samples:
        raise ValueError("At least one speed sample is required")
    if not 0.0 <= percentile_value <= 100.0:
        raise ValueError("percentile must be between 0 and 100")

    rank = (len(samples) - 1) * percentile_value / 100.0
    lower = math.floor(rank)
    upper = math.ceil(rank)
    if lower == upper:
        return samples[lower]
    fraction = rank - lower
    return samples[lower] + (samples[upper] - samples[lower]) * fraction


def calibrate_speed_for_100(
    speeds: Iterable[float],
    *,
    percentile_value: float = 95.0,
    target_activity_level: float = 80.0,
) -> CalibrationResult:
    """Map a normal-speed percentile to the requested activity level."""
    samples = []
    for speed in speeds:
        normalized_speed = float(speed)
        if normalized_speed >= 0.0:
            samples.append(normalized_speed)
    if not 0.0 < target_activity_level <= 100.0:
        raise ValueError("target_activity_level must be in (0, 100]")

    percentile_speed = percentile(samples, percentile_value)
    if percentile_speed <= 0.0:
        raise ValueError("The calibrated percentile speed must be positive")

    return CalibrationResult(
        sample_count=len(samples),
        percentile=percentile_value,
        percentile_speed=percentile_speed,
        target_activity_level=target_activity_level,
        speed_for_100=(
            percentile_speed / (target_activity_level / 100.0)
        ),
    )


def load_jsonl_speeds(
    path: Path,
    *,
    source_speed_for_100: float | None = None,
) -> list[float]:
    """Load raw speeds, or approximately recover them from legacy scores."""
    if source_speed_for_100 is not None and source_speed_for_100 <= 0:
        raise ValueError("source_speed_for_100 must be greater than zero")

    speeds: list[float] = []
    with path.open("r", encoding="utf-8") as stream:
        for line_number, line in enumerate(stream, start=1):
            if not line.strip():
                continue
            try:
                record = json.loads(line)
            except json.JSONDecodeError as exc:
                raise ValueError(
                    f"Invalid JSON at {path}:{line_number}: {exc.msg}"
                ) from exc

            if record.get("reliable") is False:
                continue

            raw_speed = record.get("averageNormalizedSpeed")
            if raw_speed is None:
                raw_speed = record.get("average_normalized_speed")
            if raw_speed is not None:
                speeds.append(float(raw_speed))
                continue

            activity_level = record.get("activityLevel")
            if activity_level is not None and source_speed_for_100 is not None:
                speeds.append(
                    float(activity_level) / 100.0 * source_speed_for_100
                )

    if not speeds:
        raise ValueError(
            "No speed samples found. Store averageNormalizedSpeed, or pass "
            "--source-speed-for-100 for a legacy activityLevel-only file."
        )
    return speeds


def _parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description=(
            "Calculate ACTIVITY_P95_SPEED and the resulting 100-point speed "
            "from normal-behavior JSONL data."
        )
    )
    parser.add_argument("jsonl", type=Path)
    parser.add_argument("--percentile", type=float, default=95.0)
    parser.add_argument("--target-activity-level", type=float, default=80.0)
    parser.add_argument(
        "--source-speed-for-100",
        type=float,
        default=None,
        help=(
            "Legacy scale used to recover approximate speeds when the file "
            "contains only activityLevel"
        ),
    )
    return parser


def main() -> int:
    args = _parser().parse_args()
    speeds = load_jsonl_speeds(
        args.jsonl,
        source_speed_for_100=args.source_speed_for_100,
    )
    result = calibrate_speed_for_100(
        speeds,
        percentile_value=args.percentile,
        target_activity_level=args.target_activity_level,
    )
    print(f"samples={result.sample_count}")
    print(f"ACTIVITY_P95_SPEED={result.percentile_speed:.8f}")
    print(f"ACTIVITY_P95_TARGET_LEVEL={result.target_activity_level:g}")
    print(f"computed_speed_for_100={result.speed_for_100:.8f}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
