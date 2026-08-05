"""Interactive physical test for pumps, cooler and the feeder servo.

This file intentionally bypasses both DRY RUN flags. Run it manually with
main.py stopped. Every GPIO is initialized OFF and restored OFF in finally.
"""

import time

import config
from device_controller import DeviceController
from feeder_test import run as run_feeder_test


TESTS = (
    ("cooler", "냉각팬", 2_000),
    ("air", "에어펌프", 2_000),
    ("waterPump", "담수 보충펌프", 1_000),
)


def _ask_run(label):
    answer = input(
        "\n%s을(를) 실제로 작동하려면 YES, 건너뛰려면 Enter: "
        % label
    ).strip().upper()
    return answer == "YES"


def _ask_moved(label):
    answer = input(
        "%s이(가) 실제로 작동했습니까? y/n: " % label
    ).strip().lower()
    return answer == "y"


def _all_off(controller):
    controller.apply(
        {
            "cooler": False,
            "air": False,
            "waterPump": False,
        }
    )


def _test_gpio_device(controller, device, label, duration_ms):
    if not _ask_run(label):
        return "SKIPPED"
    if device == "waterPump":
        print("[CHECK] 펌프 흡입부가 물에 잠겨 있는지 확인하세요. 공회전 금지")

    _all_off(controller)
    changes = controller.apply({device: True})
    if controller.state().get(device) is not True:
        print("[FAIL] %s ON 출력 실패: %s" % (label, changes))
        return "FAILED"

    try:
        print("[TEST] %s ON %dms" % (label, duration_ms))
        time.sleep_ms(int(duration_ms))
    finally:
        _all_off(controller)
        print("[SAFE] %s OFF" % label)
    return "PASSED" if _ask_moved(label) else "FAILED"


def _test_feeder():
    label = "급여기 서보"
    if not _ask_run(label):
        return "SKIPPED"
    print("[CHECK] 외부 5V, 공통 GND, OE-GND, 빈 급여통을 확인하세요.")
    print("[TEST] 140도 -> 130도 0.5초 -> 140도")
    try:
        run_feeder_test()
    except Exception as error:
        print("[FAIL] 급여기 테스트 오류:", error)
        return "FAILED"
    return "PASSED" if _ask_moved(label) else "FAILED"


def run():
    print("=== Smart Fish Tank 실제 액추에이터 점검 ===")
    print("main.py를 중지하고, 각 부하의 외부 전원과 공통 GND를 확인하세요.")
    print("이 스크립트는 DEVICE_DRY_RUN과 FEEDER_DRY_RUN을 무시합니다.")
    print("모든 장치는 한 번에 하나씩 짧게 작동한 뒤 OFF됩니다.")

    controller = DeviceController(
        dry_run=False,
        pins={
            "cooler": config.PIN_COOLER,
            "air": config.PIN_AIR,
            "waterPump": config.PIN_WATER_PUMP,
        },
        active_high=config.DEVICE_OUTPUT_ACTIVE_HIGH,
        enabled=config.DEVICE_ENABLED,
        water_pump_max_run_ms=config.WATER_PUMP_MAX_RUN_MS,
    )
    results = {}
    try:
        for device, label, duration_ms in TESTS:
            results[label] = _test_gpio_device(
                controller,
                device,
                label,
                duration_ms,
            )
        _all_off(controller)
        results["급여기 서보"] = _test_feeder()
    finally:
        controller.shutdown()
        print("\n[SAFE] 모든 GPIO OFF")

    print("\n=== 점검 결과 ===")
    for label in ("냉각팬", "에어펌프", "담수 보충펌프", "급여기 서보"):
        print("%s: %s" % (label, results.get(label, "NOT_RUN")))
    if any(value == "FAILED" for value in results.values()):
        print("[RESULT] 실패한 장치의 전원·극성·배선을 확인하세요.")
        return False
    if any(value == "SKIPPED" for value in results.values()):
        print("[RESULT] 건너뛴 장치가 있어 전체 확인은 완료되지 않았습니다.")
        return False
    print("[RESULT] 모든 액추에이터의 실제 작동을 확인했습니다.")
    return True


if __name__ == "__main__":
    run()
