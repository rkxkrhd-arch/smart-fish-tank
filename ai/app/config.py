"""Environment-based application configuration."""

from __future__ import annotations

import os
from dataclasses import dataclass
from pathlib import Path
from typing import Union

try:
    from dotenv import load_dotenv
except ImportError:  # The container can also provide variables directly.
    load_dotenv = None


TankId = Union[int, str]


def _required(name: str) -> str:
    value = os.getenv(name)
    if value is None or not value.strip():
        raise ValueError(f"Required environment variable is missing: {name}")
    return value.strip()


def _as_bool(name: str, default: bool) -> bool:
    raw = os.getenv(name)
    if raw is None:
        return default
    normalized = raw.strip().lower()
    if normalized in {"1", "true", "yes", "on"}:
        return True
    if normalized in {"0", "false", "no", "off"}:
        return False
    raise ValueError(f"{name} must be true or false, got: {raw!r}")


def _as_int(name: str, default: int) -> int:
    return int(os.getenv(name, str(default)))


def _as_float(name: str, default: float) -> float:
    return float(os.getenv(name, str(default)))


def _activity_speed_for_100(
    p95_speed: float | None,
    target_level: float,
) -> float:
    if p95_speed is None:
        return _as_float("ACTIVITY_SPEED_FOR_100", 0.20)
    if p95_speed <= 0:
        raise ValueError("ACTIVITY_P95_SPEED must be greater than zero")
    if not 0.0 < target_level <= 100.0:
        raise ValueError(
            "ACTIVITY_P95_TARGET_LEVEL must be greater than 0 and at most 100"
        )
    return p95_speed / (target_level / 100.0)


def _tank_id(raw: str) -> TankId:
    return int(raw) if raw.isdigit() else raw


@dataclass(frozen=True)
class Settings:
    tank_id: TankId
    tank_key: str
    mqtt_host: str
    mqtt_port: int
    mqtt_username: str
    mqtt_password: str
    mqtt_client_id: str
    mqtt_qos: int
    mqtt_connect_timeout_seconds: float
    mqtt_heartbeat_interval_seconds: float
    video_source: str
    video_loop: bool
    camera_width: int
    camera_height: int
    video_read_failure_threshold: int
    video_read_retry_seconds: float
    video_reconnect_delay_seconds: float
    video_frame_wait_timeout_seconds: float
    model_path: Path
    model_name: str
    model_imgsz: int
    model_confidence: float
    model_class_id: int
    model_device: str | None
    tracker_config: str
    inference_fps: float
    report_interval_seconds: float
    activity_window_seconds: float
    activity_p95_speed: float | None
    activity_p95_target_level: float
    activity_speed_for_100: float
    min_detection_ratio: float
    min_activity_samples: int
    max_track_gap_seconds: float
    min_normalized_speed: float
    max_normalized_speed: float
    publish_when_unreliable: bool
    low_activity_threshold: int
    high_activity_threshold: int
    low_activity_duration_seconds: float
    high_activity_duration_seconds: float
    normal_recovery_seconds: float
    log_level: str

    @classmethod
    def from_env(cls, env_file: str | Path | None = None) -> "Settings":
        if load_dotenv is not None:
            load_dotenv(dotenv_path=env_file, override=False)

        ai_root = Path(__file__).resolve().parents[1]
        model_path = Path(
            os.getenv("MODEL_PATH", str(ai_root / "models" / "best.pt"))
        ).expanduser()
        if not model_path.is_absolute():
            model_path = ai_root / model_path
        device = os.getenv("MODEL_DEVICE", "0").strip()
        activity_p95_raw = os.getenv("ACTIVITY_P95_SPEED", "").strip()
        activity_p95_speed = (
            float(activity_p95_raw) if activity_p95_raw else None
        )
        activity_p95_target_level = _as_float(
            "ACTIVITY_P95_TARGET_LEVEL", 80.0
        )
        activity_speed_for_100 = _activity_speed_for_100(
            activity_p95_speed,
            activity_p95_target_level,
        )

        settings = cls(
            tank_id=_tank_id(_required("TANK_ID")),
            tank_key=_required("TANK_KEY"),
            mqtt_host=os.getenv("MQTT_HOST", "i15e205.p.ssafy.io").strip(),
            mqtt_port=_as_int("MQTT_PORT", 1883),
            mqtt_username=_required("MQTT_USERNAME"),
            mqtt_password=_required("MQTT_PASSWORD"),
            mqtt_client_id=os.getenv(
                "MQTT_CLIENT_ID", "jetson-e205-vision"
            ).strip(),
            mqtt_qos=_as_int("MQTT_QOS", 1),
            mqtt_connect_timeout_seconds=_as_float(
                "MQTT_CONNECT_TIMEOUT_SECONDS", 10.0
            ),
            mqtt_heartbeat_interval_seconds=_as_float(
                "MQTT_HEARTBEAT_INTERVAL_SECONDS", 30.0
            ),
            video_source=os.getenv("VIDEO_SOURCE", "/dev/video0").strip(),
            video_loop=_as_bool("VIDEO_LOOP", False),
            camera_width=_as_int("CAMERA_WIDTH", 1920),
            camera_height=_as_int("CAMERA_HEIGHT", 1080),
            video_read_failure_threshold=_as_int(
                "VIDEO_READ_FAILURE_THRESHOLD", 5
            ),
            video_read_retry_seconds=_as_float(
                "VIDEO_READ_RETRY_SECONDS", 0.2
            ),
            video_reconnect_delay_seconds=_as_float(
                "VIDEO_RECONNECT_DELAY_SECONDS", 2.0
            ),
            video_frame_wait_timeout_seconds=_as_float(
                "VIDEO_FRAME_WAIT_TIMEOUT_SECONDS", 2.0
            ),
            model_path=model_path,
            model_name=os.getenv(
                "MODEL_NAME", "yolo26n-fish-v5"
            ).strip(),
            model_imgsz=_as_int("MODEL_IMGSZ", 640),
            model_confidence=_as_float("MODEL_CONFIDENCE", 0.40),
            model_class_id=_as_int("MODEL_CLASS_ID", 0),
            model_device=device or None,
            tracker_config=os.getenv("TRACKER_CONFIG", "bytetrack.yaml").strip(),
            inference_fps=_as_float("INFERENCE_FPS", 5.0),
            report_interval_seconds=_as_float(
                "REPORT_INTERVAL_SECONDS", 5.0
            ),
            activity_window_seconds=_as_float(
                "ACTIVITY_WINDOW_SECONDS", 60.0
            ),
            activity_p95_speed=activity_p95_speed,
            activity_p95_target_level=activity_p95_target_level,
            activity_speed_for_100=activity_speed_for_100,
            min_detection_ratio=_as_float("MIN_DETECTION_RATIO", 0.50),
            min_activity_samples=_as_int("MIN_ACTIVITY_SAMPLES", 3),
            max_track_gap_seconds=_as_float("MAX_TRACK_GAP_SECONDS", 2.0),
            min_normalized_speed=_as_float(
                "MIN_NORMALIZED_SPEED", 0.003
            ),
            max_normalized_speed=_as_float(
                "MAX_NORMALIZED_SPEED", 0.50
            ),
            publish_when_unreliable=_as_bool(
                "PUBLISH_WHEN_UNRELIABLE", False
            ),
            low_activity_threshold=_as_int("LOW_ACTIVITY_THRESHOLD", 5),
            high_activity_threshold=_as_int("HIGH_ACTIVITY_THRESHOLD", 90),
            low_activity_duration_seconds=_as_float(
                "LOW_ACTIVITY_DURATION_SECONDS", 30.0
            ),
            high_activity_duration_seconds=_as_float(
                "HIGH_ACTIVITY_DURATION_SECONDS", 30.0
            ),
            normal_recovery_seconds=_as_float(
                "NORMAL_RECOVERY_SECONDS", 15.0
            ),
            log_level=os.getenv("LOG_LEVEL", "INFO").upper(),
        )
        settings.validate()
        return settings

    def validate(self) -> None:
        if self.mqtt_qos not in {0, 1, 2}:
            raise ValueError("MQTT_QOS must be 0, 1, or 2")
        if not 0.0 <= self.model_confidence <= 1.0:
            raise ValueError("MODEL_CONFIDENCE must be between 0 and 1")
        if not 0.0 <= self.min_detection_ratio <= 1.0:
            raise ValueError("MIN_DETECTION_RATIO must be between 0 and 1")
        if not 0.0 < self.activity_p95_target_level <= 100.0:
            raise ValueError(
                "ACTIVITY_P95_TARGET_LEVEL must be greater than 0 and "
                "at most 100"
            )
        if (
            self.activity_p95_speed is not None
            and self.activity_p95_speed <= 0
        ):
            raise ValueError("ACTIVITY_P95_SPEED must be greater than zero")
        if self.min_normalized_speed < 0:
            raise ValueError("MIN_NORMALIZED_SPEED cannot be negative")
        if self.max_normalized_speed <= self.min_normalized_speed:
            raise ValueError(
                "MAX_NORMALIZED_SPEED must be greater than "
                "MIN_NORMALIZED_SPEED"
            )
        if not (
            0
            <= self.low_activity_threshold
            < self.high_activity_threshold
            <= 100
        ):
            raise ValueError(
                "Activity thresholds must satisfy "
                "0 <= LOW_ACTIVITY_THRESHOLD < HIGH_ACTIVITY_THRESHOLD <= 100"
            )
        positive_values = {
            "INFERENCE_FPS": self.inference_fps,
            "REPORT_INTERVAL_SECONDS": self.report_interval_seconds,
            "ACTIVITY_WINDOW_SECONDS": self.activity_window_seconds,
            "ACTIVITY_SPEED_FOR_100": self.activity_speed_for_100,
            "MQTT_HEARTBEAT_INTERVAL_SECONDS": (
                self.mqtt_heartbeat_interval_seconds
            ),
            "VIDEO_READ_RETRY_SECONDS": self.video_read_retry_seconds,
            "VIDEO_RECONNECT_DELAY_SECONDS": (
                self.video_reconnect_delay_seconds
            ),
            "VIDEO_FRAME_WAIT_TIMEOUT_SECONDS": (
                self.video_frame_wait_timeout_seconds
            ),
            "LOW_ACTIVITY_DURATION_SECONDS": (
                self.low_activity_duration_seconds
            ),
            "HIGH_ACTIVITY_DURATION_SECONDS": (
                self.high_activity_duration_seconds
            ),
            "NORMAL_RECOVERY_SECONDS": self.normal_recovery_seconds,
        }
        for name, value in positive_values.items():
            if value <= 0:
                raise ValueError(f"{name} must be greater than zero")
        if self.video_read_failure_threshold <= 0:
            raise ValueError(
                "VIDEO_READ_FAILURE_THRESHOLD must be greater than zero"
            )
