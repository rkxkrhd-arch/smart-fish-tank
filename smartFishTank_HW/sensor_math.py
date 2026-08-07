"""Pure sensor conversion helpers."""

AMMONIA_STAGES = ("SAFE", "ALERT", "ALARM", "TOXIC")
AMMONIA_CALIBRATION_METHOD = "tcs34725-printed-reference-v2"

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


def _finite_number(value, label):
    try:
        parsed = float(value)
    except (TypeError, ValueError):
        raise ValueError("%s must be numeric" % label)
    if parsed != parsed:
        raise ValueError("%s must be finite" % label)
    try:
        if abs(parsed) == float("inf"):
            raise ValueError("%s must be finite" % label)
    except OverflowError:
        raise ValueError("%s must be finite" % label)
    return parsed


def aggregate_color_samples(samples):
    """Aggregate paired TCS34725 samples identically for calibration and use."""

    samples = list(samples or ())
    if not samples:
        raise ValueError("at least one TCS34725 sample is required")

    clear_values = []
    channel_values = {"red": [], "green": [], "blue": []}
    ratio_values = {
        "redRatio": [],
        "greenRatio": [],
        "blueRatio": [],
    }
    max_counts = []
    saturated = False

    for sample in samples:
        if not isinstance(sample, dict):
            raise ValueError("TCS34725 sample must be an object")
        clear = _finite_number(sample.get("clear"), "clear")
        if clear <= 0:
            raise ValueError("clear must be greater than zero")
        clear_values.append(clear)

        for channel in ("red", "green", "blue"):
            value = _finite_number(sample.get(channel), channel)
            channel_values[channel].append(value)
            ratio_key = channel + "Ratio"
            ratio = sample.get(ratio_key)
            if ratio is None:
                ratio = value / clear
            ratio_values[ratio_key].append(
                _finite_number(ratio, ratio_key)
            )

        max_count = sample.get("maxCount")
        if max_count is not None:
            max_counts.append(int(max_count))
        saturated = saturated or bool(sample.get("saturated", False))

    clear_median = int(median(clear_values))
    red_median = int(median(channel_values["red"]))
    green_median = int(median(channel_values["green"]))
    blue_median = int(median(channel_values["blue"]))
    ratio_spread = {
        key: max(values) - min(values)
        for key, values in ratio_values.items()
    }
    clear_spread_ratio = (
        (max(clear_values) - min(clear_values)) / float(clear_median)
        if clear_median > 0
        else 0.0
    )

    max_count = min(max_counts) if max_counts else 65535
    saturation_limit = max(1, int(max_count * 0.99))
    saturated = saturated or (
        max(clear_median, red_median, green_median, blue_median)
        >= saturation_limit
    )

    return {
        "clear": clear_median,
        "red": red_median,
        "green": green_median,
        "blue": blue_median,
        "redRatio": median(ratio_values["redRatio"]),
        "greenRatio": median(ratio_values["greenRatio"]),
        "blueRatio": median(ratio_values["blueRatio"]),
        "ratioSpread": ratio_spread,
        "clearSpreadRatio": clear_spread_ratio,
        "maxCount": int(max_count),
        "saturated": bool(saturated),
        "sampleCount": len(samples),
    }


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


def profile_distance_pairs(profiles):
    pairs = []
    for left_index in range(len(AMMONIA_STAGES)):
        for right_index in range(left_index + 1, len(AMMONIA_STAGES)):
            left = AMMONIA_STAGES[left_index]
            right = AMMONIA_STAGES[right_index]
            pairs.append(
                (left, right, color_distance(profiles[left], profiles[right]))
            )
    return pairs


def classify_ammonia(raw, calibration):
    if not calibration.get("calibrated", False):
        return (
            None,
            "UNCALIBRATED",
            None,
            {},
            (
                "AMMONIA_RECALIBRATION_REQUIRED"
                if calibration.get("requiresRecalibration", False)
                else "AMMONIA_NOT_CALIBRATED"
            ),
        )

    if calibration.get("method") != AMMONIA_CALIBRATION_METHOD:
        return (
            None,
            "UNCALIBRATED",
            None,
            {},
            "AMMONIA_RECALIBRATION_REQUIRED",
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
