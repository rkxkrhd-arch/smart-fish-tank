"""Interactive two-point pH calibration for SEN0161-V2 + ADS1115."""

import time

from machine import I2C, Pin

import config
from calibration import save_ph_calibration
from drivers.ads1115 import ADS1115
from sensor_math import median, voltage_to_ph


def _capture_millivolts(sensor, label):
    print("\n[%s] 센서를 표준용액에 넣고 값이 안정될 때까지 기다리세요." % label)
    input("안정되었으면 Enter를 누르세요: ")

    for _ in range(max(0, int(config.PH_CALIBRATION_DISCARD_COUNT))):
        sensor.read_raw(config.ADS1115_PH_CHANNEL)
        time.sleep_ms(int(config.PH_CALIBRATION_SAMPLE_DELAY_MS))

    values = []
    count = max(3, int(config.PH_CALIBRATION_SAMPLE_COUNT))
    for index in range(count):
        raw = sensor.read_raw(config.ADS1115_PH_CHANNEL)
        millivolts = sensor.raw_to_voltage(raw) * 1000.0
        values.append(millivolts)
        if (index + 1) % 5 == 0 or index + 1 == count:
            print(
                "[%s] %d/%d %.1fmV"
                % (label, index + 1, count, millivolts)
            )
        time.sleep_ms(int(config.PH_CALIBRATION_SAMPLE_DELAY_MS))

    measured = float(median(values))
    spread = max(values) - min(values)
    print(
        "[%s] 중앙값=%.1fmV 범위=%.1fmV"
        % (label, measured, spread)
    )
    if spread > float(config.PH_CALIBRATION_MAX_SPREAD_MV):
        raise RuntimeError(
            "%s 측정값이 불안정합니다(범위 %.1fmV). "
            "프로브와 전원을 확인한 뒤 다시 측정하세요."
            % (label, spread)
        )
    return measured


def run():
    print("=== SEN0161-V2 pH 2점 보정 ===")
    print("main.py를 중지한 상태에서 실행하세요.")
    print("pH 7.00과 pH 4.00 표준용액이 모두 필요합니다.")
    print("용액을 바꿀 때 프로브를 증류수로 헹구고 가볍게 물기만 제거하세요.")

    i2c = I2C(
        0,
        sda=Pin(config.PIN_I2C0_SDA),
        scl=Pin(config.PIN_I2C0_SCL),
        freq=config.I2C0_FREQUENCY,
    )
    addresses = i2c.scan()
    print("감지된 I2C0 장치:", ["0x%02X" % value for value in addresses])
    if config.ADS1115_ADDRESS not in addresses:
        raise RuntimeError(
            "ADS1115를 주소 0x%02X에서 찾을 수 없습니다."
            % config.ADS1115_ADDRESS
        )

    sensor = ADS1115(
        i2c,
        config.ADS1115_ADDRESS,
        gain=config.ADS1115_GAIN_VOLTS,
        data_rate=config.ADS1115_DATA_RATE,
    )
    neutral_mv = _capture_millivolts(sensor, "pH 7.00")
    print("\n프로브를 증류수로 충분히 헹군 뒤 pH 4.00 용액으로 옮기세요.")
    acid_mv = _capture_millivolts(sensor, "pH 4.00")

    if abs(neutral_mv - acid_mv) < 10.0:
        raise RuntimeError(
            "두 표준용액의 전압 차이가 10mV 미만입니다. 배선과 용액을 확인하세요."
        )
    verification = voltage_to_ph(
        neutral_mv / 1000.0,
        neutral_mv,
        acid_mv,
    )
    print("\n보정 후보:")
    print("pH 7.00 = %.1fmV" % neutral_mv)
    print("pH 4.00 = %.1fmV" % acid_mv)
    print("중성점 역산 확인 = %.2f" % verification)
    if input("저장하려면 SAVE를 입력하세요: ").strip().upper() != "SAVE":
        print("보정값을 저장하지 않았습니다.")
        return False

    save_ph_calibration(neutral_mv, acid_mv)
    print("보정값을 %s에 안전하게 저장했습니다." % config.CALIBRATION_FILE)
    print("main.py를 다시 실행하거나 Pico를 재부팅하세요.")
    return True


try:
    run()
except KeyboardInterrupt:
    print("pH 보정을 중지했습니다.")
except Exception as error:
    print("pH 보정에 실패했습니다:", error)
    raise
