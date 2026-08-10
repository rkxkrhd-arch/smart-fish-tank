"""Continuously print the calibrated TCS34725 ammonia classification."""

import time

from sensors import SensorManager


LOG_INTERVAL_MS = 1000

STAGE_LABELS = {
    "SAFE": "안전(SAFE)",
    "ALERT": "주의(ALERT)",
    "ALARM": "경고(ALARM)",
    "TOXIC": "위험(TOXIC)",
}

STATUS_LABELS = {
    "CLASSIFIED": "분류 완료",
    "STABILIZING": "확정 대기",
    "UNCALIBRATED": "보정되지 않음",
    "OUT_OF_PROFILE": "보정 범위 밖",
    "UNCERTAIN": "판정 불확실",
    "SENSOR_INVALID": "센서 오류",
}

ERROR_LABELS = {
    "TCS34725_NOT_AVAILABLE": "TCS34725 센서를 찾을 수 없음",
    "TCS34725_SATURATED": "측정값 포화(너무 밝음)",
    "TCS34725_TOO_DARK": "측정값 부족(너무 어두움)",
    "AMMONIA_NOT_CALIBRATED": "암모니아 색상 보정이 필요함",
    "AMMONIA_RECALIBRATION_REQUIRED": "인쇄 기준색을 센서로 전체 재보정 필요",
    "AMMONIA_PROFILE_MISSING": "암모니아 기준색 정보가 없음",
    "AMMONIA_OUT_OF_PROFILE": "측정 색상이 보정 범위를 벗어남",
    "AMMONIA_COLOR_AMBIGUOUS": "기준색 사이의 구분이 불확실함",
}


def _label(mapping, value, fallback="-"):
    if value is None:
        return fallback
    return mapping.get(value, str(value))


def _format_confidence(value):
    if value is None:
        return "-"
    return "%.3f" % float(value)


def _format_raw(raw):
    if not raw:
        return "C=- R=- G=- B=-"
    return "C=%d R=%d G=%d B=%d" % (
        raw["clear"],
        raw["red"],
        raw["green"],
        raw["blue"],
    )


def _print_result(result):
    stage = _label(STAGE_LABELS, result.get("stage"), "판정 불가")
    status = _label(STATUS_LABELS, result.get("classificationStatus"))
    error = _label(ERROR_LABELS, result.get("error"), "없음")
    confirmed = "예" if result.get("confirmed") else "아니오"
    valid = "정상" if result.get("valid") else "오류"
    calibrated = "완료" if result.get("calibrated") else "미완료"

    print(
        "[암모니아] 감지=%s | 확정=%s | 센서=%s | 보정=%s | "
        "상태=%s | 신뢰도=%s | %s | 오류=%s"
        % (
            stage,
            confirmed,
            valid,
            calibrated,
            status,
            _format_confidence(result.get("confidence")),
            _format_raw(result.get("raw")),
            error,
        )
    )


def run():
    print("암모니아 컬러 센서 상시 테스트를 시작합니다.")
    print("1초마다 현재 판정값을 출력합니다. 종료하려면 Ctrl+C를 누르세요.")

    sensor_manager = SensorManager()

    while True:
        started_ms = time.ticks_ms()

        # 실제 펌웨어와 동일한 중앙값 측정, 색상 분류 및 연속 확정
        # 로직을 사용한다. 반복 중 다른 센서를 읽거나 장치를 제어하지 않는다.
        result = sensor_manager._read_ammonia_input()
        _print_result(result)

        elapsed_ms = time.ticks_diff(time.ticks_ms(), started_ms)
        remaining_ms = LOG_INTERVAL_MS - elapsed_ms
        if remaining_ms > 0:
            time.sleep_ms(remaining_ms)


try:
    run()
except KeyboardInterrupt:
    print("암모니아 컬러 센서 테스트를 종료합니다.")
except Exception as error:
    print("암모니아 컬러 센서 테스트에 실패했습니다:", error)
    raise
