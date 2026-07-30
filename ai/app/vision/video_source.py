"""OpenCV-backed MP4, USB camera, and RTSP video source."""

from __future__ import annotations

import threading
import time
from typing import Any


def _opencv_source(source: str) -> str | int:
    stripped = source.strip()
    return int(stripped) if stripped.isdigit() else stripped


def is_reconnectable_source(source: str) -> bool:
    """Return whether a source is expected to keep producing live frames."""
    normalized = source.strip().lower()
    return normalized.isdigit() or normalized.startswith(
        (
            "/dev/video",
            "rtsp://",
            "rtsps://",
            "http://",
            "https://",
            "tcp://",
            "udp://",
            "v4l2://",
        )
    )


class VideoSource:
    def __init__(
        self,
        source: str,
        *,
        width: int | None = None,
        height: int | None = None,
        loop: bool = False,
        frame_wait_timeout_seconds: float = 2.0,
    ) -> None:
        if frame_wait_timeout_seconds <= 0:
            raise ValueError(
                "frame_wait_timeout_seconds must be greater than zero"
            )
        self.source = source
        self.width = width
        self.height = height
        self.loop = loop
        self.frame_wait_timeout_seconds = frame_wait_timeout_seconds
        self._cv2: Any | None = None
        self._capture: Any | None = None
        self._frame_condition = threading.Condition()
        self._reader_stop: threading.Event | None = None
        self._reader_thread: threading.Thread | None = None
        self._latest_frame: Any | None = None
        self._frame_sequence = 0
        self._delivered_sequence = 0
        self._reader_failed = False

    @property
    def reconnectable(self) -> bool:
        return is_reconnectable_source(self.source)

    def open(self) -> "VideoSource":
        try:
            import cv2
        except ImportError as exc:
            raise RuntimeError("OpenCV is required to open a video source") from exc

        self.close()
        capture = cv2.VideoCapture(_opencv_source(self.source))
        if self.width:
            capture.set(cv2.CAP_PROP_FRAME_WIDTH, self.width)
        if self.height:
            capture.set(cv2.CAP_PROP_FRAME_HEIGHT, self.height)
        capture.set(cv2.CAP_PROP_BUFFERSIZE, 1)

        if not capture.isOpened():
            capture.release()
            raise RuntimeError(f"Unable to open video source: {self.source}")

        self._cv2 = cv2
        with self._frame_condition:
            self._capture = capture
            self._latest_frame = None
            self._frame_sequence = 0
            self._delivered_sequence = 0
            self._reader_failed = False

        if self.reconnectable:
            stop_event = threading.Event()
            reader_thread = threading.Thread(
                target=self._read_live_frames,
                args=(capture, stop_event),
                name="video-source-reader",
                daemon=True,
            )
            self._reader_stop = stop_event
            self._reader_thread = reader_thread
            reader_thread.start()
        return self

    def reopen(self) -> "VideoSource":
        """Release and reopen a live source after a read failure."""
        return self.open()

    def read(self) -> tuple[bool, Any | None]:
        if self._capture is None:
            raise RuntimeError("Video source is not open")

        if self.reconnectable:
            return self._read_latest_live_frame()

        ok, frame = self._capture.read()
        if ok:
            return True, frame

        if self.loop and self._cv2 is not None:
            self._capture.set(self._cv2.CAP_PROP_POS_FRAMES, 0)
            return self._capture.read()

        return False, None

    def close(self) -> None:
        stop_event = self._reader_stop
        reader_thread = self._reader_thread
        if stop_event is not None:
            stop_event.set()

        with self._frame_condition:
            capture = self._capture
            self._capture = None
            self._frame_condition.notify_all()

        if capture is not None:
            capture.release()
        if (
            reader_thread is not None
            and reader_thread is not threading.current_thread()
        ):
            reader_thread.join(timeout=2.0)

        with self._frame_condition:
            self._reader_stop = None
            self._reader_thread = None
            self._latest_frame = None
            self._frame_sequence = 0
            self._delivered_sequence = 0
            self._reader_failed = False

    def _read_live_frames(
        self, capture: Any, stop_event: threading.Event
    ) -> None:
        while not stop_event.is_set():
            ok, frame = capture.read()
            if not ok:
                with self._frame_condition:
                    if (
                        not stop_event.is_set()
                        and capture is self._capture
                    ):
                        self._reader_failed = True
                    self._frame_condition.notify_all()
                return

            with self._frame_condition:
                if stop_event.is_set() or capture is not self._capture:
                    return
                self._latest_frame = frame
                self._frame_sequence += 1
                self._frame_condition.notify_all()

    def _read_latest_live_frame(self) -> tuple[bool, Any | None]:
        deadline = time.monotonic() + self.frame_wait_timeout_seconds
        with self._frame_condition:
            while True:
                if self._frame_sequence > self._delivered_sequence:
                    self._delivered_sequence = self._frame_sequence
                    return True, self._latest_frame
                if self._reader_failed or self._capture is None:
                    return False, None

                remaining = deadline - time.monotonic()
                if remaining <= 0:
                    return False, None
                self._frame_condition.wait(remaining)

    def __enter__(self) -> "VideoSource":
        return self.open()

    def __exit__(self, _exc_type: object, _exc: object, _tb: object) -> None:
        self.close()
