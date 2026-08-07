import time

from machine import I2C, Pin

import config
from calibration import load_calibration, save_calibration
from sensor_math import (
    AMMONIA_CALIBRATION_METHOD,
    AMMONIA_STAGES,
    aggregate_color_samples,
    profile_distance_pairs,
)
from drivers.tcs34725 import TCS34725


STAGE_LABELS = {
    "SAFE": "안전(SAFE)",
    "ALERT": "주의(ALERT)",
    "ALARM": "경고(ALARM)",
    "TOXIC": "위험(TOXIC)",
}


def _round(value, digits=5):
    return round(float(value), digits)


def _select_stages():
    print("\n보정 범위를 선택하세요.")
    print("1. 안전(SAFE)만 다시 보정")
    print("2. 네 가지 인쇄 기준색 전체 보정")
    choice = input("선택 [기본값: 1]: ").strip().upper()

    if choice in ("", "1", "SAFE"):
        print("안전(SAFE)만 다시 보정합니다.")
        print("주의(ALERT), 경고(ALARM), 위험(TOXIC) 보정값은 유지합니다.")
        return ("SAFE",)
    if choice in ("2", "ALL"):
        print("네 가지 인쇄 기준색을 모두 다시 보정합니다.")
        return AMMONIA_STAGES
    raise RuntimeError("보정 범위는 1 또는 2를 입력해주세요.")


def _load_profiles(calibration, selected_stages):
    ammonia = calibration.setdefault("ammonia", {})
    if selected_stages == AMMONIA_STAGES:
        return ammonia, {}

    if not ammonia.get("calibrated", False):
        raise RuntimeError(
            "기존 암모니아 보정값이 없습니다. 전체 보정을 먼저 실행해주세요."
        )

    profiles = dict(ammonia.get("profiles") or {})
    missing = [stage for stage in AMMONIA_STAGES if not profiles.get(stage)]
    if missing:
        raise RuntimeError(
            "기존 인쇄 기준색 정보가 부족합니다(%s). 전체 보정을 실행해주세요."
            % ", ".join(missing)
        )
    return ammonia, profiles


def _capture_profile(sensor, stage):
    stage_label = STAGE_LABELS.get(stage, stage)
    print("\n============================================================")
    print(stage_label, "인쇄 기준색 측정")
    print("TCS34725 감지부를 카드에 인쇄된 해당 단계의 단색 부분에 맞추세요.")
    print("글자, 검은 테두리, 흰 배경과 가운데 반응 원판은 피해주세요.")
    print("센서 거리, 차광막, 흰색 조명은 실제 판정 때와 동일하게 고정하세요.")
    input(
        "센서가 인쇄된 %s 기준색 위에 있다면 Enter 키를 누르세요: "
        % stage_label
    )

    discard_count = max(0, int(config.AMMONIA_CALIBRATION_DISCARD_COUNT))
    sample_count = max(5, int(config.AMMONIA_CALIBRATION_SAMPLE_COUNT))
    delay_ms = max(1, int(config.AMMONIA_CALIBRATION_SAMPLE_DELAY_MS))

    for _ in range(discard_count):
        sensor.read_raw()
        time.sleep_ms(delay_ms)

    samples = []
    for index in range(sample_count):
        sample = sensor.read_raw()
        if sample["saturated"]:
            raise RuntimeError(
                stage_label
                + " 인쇄 기준색 측정값이 포화되었습니다. 외부 빛을 차단하거나 센서 감도를 낮춰주세요."
            )
        if sample["clear"] < config.TCS34725_MIN_CLEAR:
            raise RuntimeError(
                stage_label
                + " 인쇄 기준색이 너무 어둡습니다. 조명과 센서 위치를 확인해주세요."
            )
        samples.append(sample)
        print("%s %d/%d 명도(C)=%d 빨강(R)=%d 초록(G)=%d 파랑(B)=%d" % (
            stage_label,
            index + 1,
            sample_count,
            sample["clear"],
            sample["red"],
            sample["green"],
            sample["blue"],
        ))
        time.sleep_ms(delay_ms)

    summary = aggregate_color_samples(samples)
    ratio_spread = summary["ratioSpread"]
    unstable_ratios = [
        name
        for name, spread in ratio_spread.items()
        if spread > config.AMMONIA_CALIBRATION_MAX_RATIO_SPREAD
    ]
    if unstable_ratios:
        raise RuntimeError(
            "%s 측정 중 색 비율 변화가 너무 큽니다(%s). "
            "센서와 카드를 고정한 뒤 다시 측정해주세요."
            % (stage_label, ", ".join(unstable_ratios))
        )
    if (
        summary["clearSpreadRatio"]
        > config.AMMONIA_CALIBRATION_MAX_CLEAR_SPREAD_RATIO
    ):
        raise RuntimeError(
            "%s 측정 중 밝기가 불안정합니다. 외부 빛을 차단하고 "
            "조명을 고정한 뒤 다시 측정해주세요." % stage_label
        )

    profile = {
        "redRatio": _round(summary["redRatio"]),
        "greenRatio": _round(summary["greenRatio"]),
        "blueRatio": _round(summary["blueRatio"]),
        "clearMedian": summary["clear"],
        "redMedian": summary["red"],
        "greenMedian": summary["green"],
        "blueMedian": summary["blue"],
        "sampleCount": summary["sampleCount"],
        "ratioSpread": {
            name: _round(spread)
            for name, spread in ratio_spread.items()
        },
        "clearSpreadRatio": _round(summary["clearSpreadRatio"]),
    }

    print(
        "%s 보정값: 빨강 비율=%.5f, 초록 비율=%.5f, 파랑 비율=%.5f, "
        "명도 중앙값=%d, 측정 횟수=%d, 밝기 변화율=%.5f"
        % (
            stage_label,
            profile["redRatio"],
            profile["greenRatio"],
            profile["blueRatio"],
            profile["clearMedian"],
            profile["sampleCount"],
            profile["clearSpreadRatio"],
        )
    )
    return profile


def _print_profile_distances(profiles):
    print("\n인쇄 기준색 간 거리")
    minimum = None
    for left, right, distance in profile_distance_pairs(profiles):
        print(
            "%s <-> %s: %.5f"
            % (
                STAGE_LABELS.get(left, left),
                STAGE_LABELS.get(right, right),
                distance,
            )
        )
        if minimum is None or distance < minimum:
            minimum = distance
    if (
        minimum is None
        or minimum < config.AMMONIA_CALIBRATION_MIN_PROFILE_DISTANCE
    ):
        raise RuntimeError(
            "일부 인쇄 기준색의 차이가 너무 작아 안전하게 구분할 수 "
            "없습니다. 기준색 위치와 센서 고정 상태를 확인한 뒤 "
            "전체 보정을 다시 실행해주세요."
        )
    return minimum


def _save(calibration):
    save_calibration(calibration)
    print("\n저장 완료:", config.CALIBRATION_FILE)


def run():
    print("Seachem Ammonia Alert 색상 보정")
    print("TCS34725가 카드의 인쇄 기준색을 직접 읽은 값으로 보정합니다.")
    print("휴대전화 화면, 사진 및 코드에 입력한 임의 RGB 값은 사용하지 않습니다.")
    print("보정 중에는 가운데 반응 원판이 아니라 인쇄된 단색 기준 부분을 사용하세요.")

    selected_stages = _select_stages()
    calibration = load_calibration()
    ammonia, profiles = _load_profiles(calibration, selected_stages)

    i2c = I2C(
        0,
        sda=Pin(config.PIN_I2C0_SDA),
        scl=Pin(config.PIN_I2C0_SCL),
        freq=config.I2C0_FREQUENCY,
    )
    addresses = i2c.scan()
    print("감지된 I2C0 장치:", ["0x%02X" % value for value in addresses])
    if config.TCS34725_ADDRESS not in addresses:
        raise RuntimeError("I2C 주소 0x29에서 TCS34725를 찾을 수 없습니다.")

    sensor = TCS34725(
        i2c,
        config.TCS34725_ADDRESS,
        integration_ms=config.TCS34725_INTEGRATION_MS,
        gain=config.TCS34725_GAIN,
    )
    print("TCS34725 장치 ID: 0x%02X" % sensor.device_id())

    for stage in selected_stages:
        profiles[stage] = _capture_profile(sensor, stage)

    minimum_distance = _print_profile_distances(profiles)

    ammonia["calibrated"] = True
    ammonia["method"] = AMMONIA_CALIBRATION_METHOD
    ammonia["requiresRecalibration"] = False
    ammonia["maxDistance"] = float(ammonia.get("maxDistance", 0.18))
    ammonia["minMargin"] = float(ammonia.get("minMargin", 0.012))
    ammonia["profiles"] = profiles
    ammonia["quality"] = {
        "minimumProfileDistance": _round(minimum_distance),
        "maximumRatioSpread": float(
            config.AMMONIA_CALIBRATION_MAX_RATIO_SPREAD
        ),
        "maximumClearSpreadRatio": float(
            config.AMMONIA_CALIBRATION_MAX_CLEAR_SPREAD_RATIO
        ),
    }
    _save(calibration)

    print("\n보정이 완료되었습니다.")
    print("1. 센서 감지부를 가운데 반응 원판 위에 다시 놓아주세요.")
    print("2. 이 스크립트를 종료하세요.")
    print("3. main.py를 실행하거나 Pico를 재부팅하세요.")
    print("4. 확정 상태(confirmed=true)인 단계만 제어 판단에 사용하세요.")


try:
    run()
except KeyboardInterrupt:
    print("보정이 중지되었습니다.")
except Exception as error:
    print("보정에 실패했습니다:", error)
    raise
