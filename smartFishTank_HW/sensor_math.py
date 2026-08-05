"""Pure sensor conversion helpers."""

AMMONIA_STAGES = ("SAFE", "ALERT", "ALARM", "TOXIC")

AMMONIA_REFERENCE_LABELS = {
    "SAFE": "<0.02 mg/L free NH3",
    "ALERT": "0.05 mg/L free NH3",
    "ALARM": "0.2 mg/L free NH3",
    "TOXIC": "0.5 mg/L free NH3",
}


def median(values):
    ordered = sorted(values)
    if not ordered:
        return None
    middle = len(ordered) // 2
    if len(ordered) % 2:
        return ordered[middle]
    return (ordered[middle - 1] + ordered[middle]) / 2.0


def voltage_to_ph(
    voltage_v,
    neutral_mv,
    acid_mv,
    neutral_ph=7.0,
    acid_ph=4.0,
):
    neutral_mv = float(neutral_mv)
    acid_mv = float(acid_mv)
    neutral_ph = float(neutral_ph)
    acid_ph = float(acid_ph)
    measured_mv = float(voltage_v) * 1000.0
    denominator = acid_mv - neutral_mv
    if abs(denominator) < 10.0:
        raise ValueError("invalid pH calibration points")
    if abs(neutral_ph - acid_ph) < 0.1:
        raise ValueError("invalid pH reference values")
    value = neutral_ph + (
        (acid_ph - neutral_ph)
        * (measured_mv - neutral_mv)
        / denominator
    )
    return max(0.0, min(14.0, value))


def color_distance(raw, profile):
    red_delta = (
        float(raw["redRatio"]) - float(profile["redRatio"])
    )
    green_delta = (
        float(raw["greenRatio"]) - float(profile["greenRatio"])
    )
    blue_delta = (
        float(raw["blueRatio"]) - float(profile["blueRatio"])
    )
    return (
        red_delta * red_delta
        + green_delta * green_delta
        + blue_delta * blue_delta
    ) ** 0.5


def classify_ammonia(raw, calibration):
    if not calibration.get("calibrated", False):
        return (
            None,
            "UNCALIBRATED",
            None,
            {},
            "AMMONIA_NOT_CALIBRATED",
        )

    profiles = calibration.get("profiles") or {}
    missing = [
        stage for stage in AMMONIA_STAGES if not profiles.get(stage)
    ]
    if missing:
        return (
            None,
            "UNCALIBRATED",
            None,
            {},
            "AMMONIA_PROFILE_MISSING",
        )

    distances = {}
    for stage in AMMONIA_STAGES:
        distances[stage] = color_distance(raw, profiles[stage])

    ordered = sorted(distances.items(), key=lambda item: item[1])
    nearest_stage, nearest_distance = ordered[0]
    second_distance = ordered[1][1]

    maximum = float(calibration.get("maxDistance", 0.18))
    minimum_margin = float(calibration.get("minMargin", 0.012))
    if maximum <= 0:
        raise ValueError(
            "ammonia maxDistance must be greater than zero"
        )
    if minimum_margin < 0:
        raise ValueError("ammonia minMargin cannot be negative")

    if nearest_distance > maximum:
        return (
            None,
            "OUT_OF_PROFILE",
            0.0,
            distances,
            "AMMONIA_OUT_OF_PROFILE",
        )

    margin = second_distance - nearest_distance
    if margin < minimum_margin:
        distance_confidence = max(
            0.0,
            min(1.0, 1.0 - nearest_distance / maximum),
        )
        margin_confidence = (
            0.0
            if minimum_margin == 0
            else max(0.0, min(1.0, margin / minimum_margin))
        )
        return (
            None,
            "UNCERTAIN",
            min(distance_confidence, margin_confidence),
            distances,
            "AMMONIA_COLOR_AMBIGUOUS",
        )

    distance_confidence = max(
        0.0,
        min(1.0, 1.0 - nearest_distance / maximum),
    )
    margin_scale = max(minimum_margin * 4.0, 0.000001)
    margin_confidence = max(
        0.0,
        min(1.0, margin / margin_scale),
    )
    confidence = min(distance_confidence, margin_confidence)

    return (
        nearest_stage,
        "CLASSIFIED",
        confidence,
        distances,
        None,
    )
