"""Pure sensor conversion helpers."""


def median(values):
    ordered = sorted(values)
    if not ordered:
        return None
    middle = len(ordered) // 2
    if len(ordered) % 2:
        return ordered[middle]
    return (ordered[middle - 1] + ordered[middle]) / 2.0


def voltage_to_ph(voltage_v, neutral_mv, acid_mv):
    neutral_mv = float(neutral_mv)
    acid_mv = float(acid_mv)
    measured_mv = float(voltage_v) * 1000.0
    denominator = neutral_mv - acid_mv
    if abs(denominator) < 10.0:
        raise ValueError("invalid pH calibration points")
    value = 7.0 + 3.0 * (measured_mv - neutral_mv) / denominator
    return max(0.0, min(14.0, value))
