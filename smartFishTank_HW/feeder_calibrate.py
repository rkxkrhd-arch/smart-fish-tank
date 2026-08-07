"""Measure and save the physical feeder's pellet-count flow rate."""

import time

import config
from calibration import save_feeder_calibration
from drivers.pca9685 import PCA9685


def _positive_integer(value, label):
    if isinstance(value, bool):
        raise ValueError("%s must be a positive integer" % label)
    try:
        parsed = int(value)
        numeric = float(value)
    except (TypeError, ValueError, OverflowError):
        raise ValueError("%s must be a positive integer" % label)
    if parsed <= 0 or numeric != float(parsed):
        raise ValueError("%s must be a positive integer" % label)
    return parsed


def calculate_pellets_per_second(
    total_pellets,
    run_duration_ms,
    run_count,
):
    pellets = _positive_integer(total_pellets, "totalPellets")
    duration_ms = _positive_integer(run_duration_ms, "runDurationMs")
    count = _positive_integer(run_count, "runCount")
    total_seconds = duration_ms * count / 1000.0
    return pellets / total_seconds


def _sleep_ms(milliseconds):
    sleeper = getattr(time, "sleep_ms", None)
    if sleeper:
        sleeper(int(milliseconds))
    else:
        time.sleep(float(milliseconds) / 1000.0)


def _set_angle(pca, angle):
    pca.servo_angle(
        config.FEEDER_CHANNEL,
        angle,
        config.FEEDER_MIN_US,
        config.FEEDER_MAX_US,
    )


def _close_feeder(pca):
    if pca is None:
        return
    try:
        _set_angle(pca, config.FEEDER_IDLE_ANGLE)
        _sleep_ms(config.FEEDER_RETURN_SETTLE_MS)
    finally:
        pca.channel_off(config.FEEDER_CHANNEL)


def _dispense_once(pca, duration_ms):
    try:
        _set_angle(pca, config.FEEDER_ACTIVE_ANGLE)
        _sleep_ms(duration_ms)
    finally:
        _close_feeder(pca)


def _open_hardware():
    from machine import I2C, Pin

    i2c = I2C(
        1,
        sda=Pin(config.PIN_I2C1_SDA),
        scl=Pin(config.PIN_I2C1_SCL),
        freq=config.I2C1_FREQUENCY,
    )
    addresses = i2c.scan()
    print("감지된 I2C1 장치:", ["0x%02X" % value for value in addresses])
    if config.PCA9685_ADDRESS not in addresses:
        raise RuntimeError(
            "I2C 주소 0x%02X에서 PCA9685를 찾을 수 없습니다."
            % config.PCA9685_ADDRESS
        )
    return PCA9685(
        i2c,
        config.PCA9685_ADDRESS,
        frequency=config.PCA9685_FREQUENCY_HZ,
    )


def _measure_total_pellets():
    while True:
        value = input("배출된 펠릿의 총 개수를 입력하세요: ").strip()
        try:
            return _positive_integer(value, "totalPellets")
        except (TypeError, ValueError) as error:
            print("1 이상의 정수로 입력해주세요:", error)


def run():
    duration_ms = int(config.FEEDER_CALIBRATION_RUN_DURATION_MS)
    run_count = int(config.FEEDER_CALIBRATION_RUN_COUNT)
    between_runs_ms = max(
        0,
        int(config.FEEDER_CALIBRATION_BETWEEN_RUNS_MS),
    )
    if duration_ms <= 0 or run_count <= 0:
        raise RuntimeError("급여기 보정 시간과 반복 횟수는 양수여야 합니다.")
    if not config.FEEDER_ENABLED:
        raise RuntimeError("FEEDER_ENABLED가 False입니다.")
    if config.FEEDER_DRY_RUN:
        raise RuntimeError(
            "FEEDER_DRY_RUN이 True입니다. 실제 보정 전에 False로 변경하세요."
        )

    print("=== 급여기 펠릿 개수 보정 ===")
    print("main.py를 중지한 상태에서 실행하세요.")
    print("급여기를 어항에서 분리하고 아래에 빈 사료받이를 놓으세요.")
    print("실제 사용할 때와 같은 사료 높이와 설치 각도를 유지하세요.")
    print("보정 중에는 사료통이나 급여기를 건드리지 마세요.")
    print(
        "급여기를 %.1f초씩 %d회 작동합니다. 총 개방시간은 %.1f초입니다."
        % (
            duration_ms / 1000.0,
            run_count,
            duration_ms * run_count / 1000.0,
        )
    )

    pca = None
    try:
        pca = _open_hardware()
        _close_feeder(pca)
        input("준비가 완료되었으면 Enter 키를 눌러 보정을 시작하세요: ")

        for index in range(run_count):
            print("급여 %d/%d 시작" % (index + 1, run_count))
            _dispense_once(pca, duration_ms)
            print("급여 %d/%d 완료" % (index + 1, run_count))
            if index + 1 < run_count and between_runs_ms > 0:
                _sleep_ms(between_runs_ms)

        total_pellets = _measure_total_pellets()
        rate = calculate_pellets_per_second(
            total_pellets,
            duration_ms,
            run_count,
        )
        average_per_run = total_pellets / float(run_count)
        five_pellet_duration_ms = int(round(5.0 / rate * 1000.0))

        print("\n보정 결과")
        print("총 펠릿 개수: %d알" % total_pellets)
        print("1회 평균: %.2f알" % average_per_run)
        print("계산된 급여 속도: %.5f알/초" % rate)
        print("5알 예상 작동시간: %dms" % five_pellet_duration_ms)
        choice = input(
            "이 값을 저장하려면 Enter, 취소하려면 다른 문자를 입력하세요: "
        ).strip()
        if choice:
            print("보정값을 저장하지 않았습니다.")
            return False

        save_feeder_calibration(
            rate,
            metadata={
                "runDurationMs": duration_ms,
                "runCount": run_count,
                "totalPellets": total_pellets,
                "averagePelletsPerRun": round(average_per_run, 5),
            },
        )
        print("보정값을 %s에 저장했습니다." % config.CALIBRATION_FILE)
        print("main.py를 다시 실행하거나 Pico를 재부팅하세요.")
        return True
    finally:
        if pca is not None:
            try:
                _close_feeder(pca)
            except Exception as error:
                print("[ERROR] 급여기 안전 복귀 실패:", error)


if __name__ == "__main__":
    try:
        run()
    except KeyboardInterrupt:
        print("급여기 보정을 중지했습니다.")
    except Exception as error:
        print("급여기 보정에 실패했습니다:", error)
        raise
