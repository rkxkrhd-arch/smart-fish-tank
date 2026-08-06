"""Smart Fish Tank AI process entry point."""

from __future__ import annotations

import logging
import signal
import threading
import time
from datetime import datetime, timezone

from app.analytics.activity import ActivityAnalyzer
from app.analytics.anomaly import ActivityStatusDetector
from app.config import Settings
from app.health.heartbeat import HeartbeatPublisher
from app.messaging.mqtt_client import MqttPublisher
from app.messaging.schemas import VisionMessage
from app.messaging.topics import heartbeat_topic, vision_topic
from app.vision.detector import YoloDetector
from app.vision.pipeline import VisionPipeline
from app.vision.tracker import ByteTrackTracker
from app.vision.video_source import VideoSource

LOGGER = logging.getLogger(__name__)


def _configure_logging(level: str) -> None:
    logging.basicConfig(
        level=getattr(logging, level, logging.INFO),
        format="%(asctime)s %(levelname)s %(name)s - %(message)s",
    )


def run(settings: Settings) -> None:
    stop = threading.Event()

    def request_stop(_signum: int, _frame: object) -> None:
        stop.set()

    signal.signal(signal.SIGINT, request_stop)
    signal.signal(signal.SIGTERM, request_stop)

    mqtt = MqttPublisher(
        host=settings.mqtt_host,
        port=settings.mqtt_port,
        username=settings.mqtt_username,
        password=settings.mqtt_password,
        client_id=settings.mqtt_client_id,
        qos=settings.mqtt_qos,
        connect_timeout_seconds=settings.mqtt_connect_timeout_seconds,
    )
    mqtt.connect()

    heartbeat = HeartbeatPublisher(
        mqtt=mqtt,
        topic=heartbeat_topic(settings.tank_key),
        tank_id=settings.tank_id,
        interval_seconds=settings.mqtt_heartbeat_interval_seconds,
    )
    heartbeat.start()

    try:
        detector = YoloDetector(
            settings.model_path,
            confidence=settings.model_confidence,
            image_size=settings.model_imgsz,
            class_id=settings.model_class_id,
            device=settings.model_device,
        )
        tracker = ByteTrackTracker(
            detector, tracker_config=settings.tracker_config
        )
        pipeline = VisionPipeline(tracker)
        activity = ActivityAnalyzer(
            window_seconds=settings.activity_window_seconds,
            speed_for_100=settings.activity_speed_for_100,
            min_detection_ratio=settings.min_detection_ratio,
            min_samples=settings.min_activity_samples,
            max_track_gap_seconds=settings.max_track_gap_seconds,
            min_normalized_speed=settings.min_normalized_speed,
            max_normalized_speed=settings.max_normalized_speed,
        )
        LOGGER.info(
            "Activity configured: window=%.1fs speedFor100=%.8f "
            "p95Speed=%s p95Target=%g jitterSpeed=%.5f maxSpeed=%.2f",
            settings.activity_window_seconds,
            settings.activity_speed_for_100,
            (
                f"{settings.activity_p95_speed:.8f}"
                if settings.activity_p95_speed is not None
                else "not-configured"
            ),
            settings.activity_p95_target_level,
            settings.min_normalized_speed,
            settings.max_normalized_speed,
        )
        status_detector = ActivityStatusDetector(
            low_activity_threshold=settings.low_activity_threshold,
            high_activity_threshold=settings.high_activity_threshold,
            low_duration_seconds=settings.low_activity_duration_seconds,
            high_duration_seconds=settings.high_activity_duration_seconds,
            recovery_seconds=settings.normal_recovery_seconds,
        )

        inference_interval = 1.0 / settings.inference_fps
        next_inference = time.monotonic()
        next_report = time.monotonic() + settings.report_interval_seconds
        topic = vision_topic(settings.tank_key)
        consecutive_read_failures = 0

        with VideoSource(
            settings.video_source,
            width=settings.camera_width,
            height=settings.camera_height,
            loop=settings.video_loop,
            frame_wait_timeout_seconds=(
                settings.video_frame_wait_timeout_seconds
            ),
        ) as source:
            LOGGER.info(
                "Vision pipeline started: source=%s model=%s topic=%s",
                settings.video_source,
                settings.model_path,
                topic,
            )
            while not stop.is_set():
                wait_seconds = next_inference - time.monotonic()
                if wait_seconds > 0:
                    stop.wait(wait_seconds)
                    if stop.is_set():
                        break

                ok, frame = source.read()
                if not ok:
                    if not source.reconnectable:
                        LOGGER.info(
                            "Video file ended: %s", settings.video_source
                        )
                        break

                    consecutive_read_failures += 1
                    if (
                        consecutive_read_failures
                        < settings.video_read_failure_threshold
                    ):
                        LOGGER.warning(
                            "Video frame read failed (%s/%s); retrying in %.1fs",
                            consecutive_read_failures,
                            settings.video_read_failure_threshold,
                            settings.video_read_retry_seconds,
                        )
                        stop.wait(settings.video_read_retry_seconds)
                        next_inference = time.monotonic()
                        continue

                    LOGGER.warning(
                        "Video frame read failed %s consecutive times; "
                        "reconnecting source",
                        consecutive_read_failures,
                    )
                    while not stop.is_set():
                        if stop.wait(settings.video_reconnect_delay_seconds):
                            break
                        try:
                            source.reopen()
                        except RuntimeError as exc:
                            LOGGER.warning(
                                "Video source reconnect failed: %s; "
                                "retrying in %.1fs",
                                exc,
                                settings.video_reconnect_delay_seconds,
                            )
                            continue

                        LOGGER.info(
                            "Video source reconnected: %s",
                            settings.video_source,
                        )
                        consecutive_read_failures = 0
                        next_inference = time.monotonic()
                        next_report = (
                            time.monotonic()
                            + settings.report_interval_seconds
                        )
                        break
                    continue

                consecutive_read_failures = 0
                observed_at = datetime.now(timezone.utc)
                observation = pipeline.process(
                    frame, observed_at=observed_at
                )
                activity.observe(observation)
                next_inference = time.monotonic() + inference_interval

                if time.monotonic() < next_report:
                    continue

                snapshot = activity.snapshot(observed_at)
                activity_status = status_detector.evaluate(
                    snapshot.activity_level,
                    reliable=snapshot.reliable,
                    observed_at=observed_at,
                )

                if snapshot.reliable or settings.publish_when_unreliable:
                    message = VisionMessage.create(
                        tank_id=settings.tank_id,
                        detected_at=observed_at,
                        activity_level=snapshot.activity_level,
                        abnormal_behavior=activity_status,
                        model=settings.model_name,
                    )
                    mid = mqtt.publish(topic, message.to_json(), retain=False)
                    LOGGER.info(
                        "Vision queued: mid=%s activity=%s status=%s "
                        "speed=%.5f validSeconds=%.1f detectionRatio=%.2f "
                        "correlationId=%s",
                        mid,
                        snapshot.activity_level,
                        activity_status.value,
                        snapshot.average_normalized_speed,
                        snapshot.valid_tracking_seconds,
                        snapshot.detection_ratio,
                        message.correlation_id,
                    )
                else:
                    LOGGER.warning(
                        "Vision report skipped: unreliable detection "
                        "ratio=%.2f samples=%s",
                        snapshot.detection_ratio,
                        snapshot.sample_count,
                    )

                while next_report <= time.monotonic():
                    next_report += settings.report_interval_seconds
    finally:
        heartbeat.stop()
        mqtt.close()
        LOGGER.info("Vision pipeline stopped")


def main() -> int:
    try:
        settings = Settings.from_env()
        _configure_logging(settings.log_level)
        run(settings)
        return 0
    except KeyboardInterrupt:
        return 130
    except Exception:
        logging.basicConfig(level=logging.INFO)
        LOGGER.exception("AI service stopped with an error")
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
