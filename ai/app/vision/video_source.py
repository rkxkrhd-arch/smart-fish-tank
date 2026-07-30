"""OpenCV-backed MP4, USB camera, and RTSP video source."""

from __future__ import annotations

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
    ) -> None:
        self.source = source
        self.width = width
        self.height = height
        self.loop = loop
        self._cv2: Any | None = None
        self._capture: Any | None = None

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
        self._capture = capture
        return self

    def reopen(self) -> "VideoSource":
        """Release and reopen a live source after a read failure."""
        return self.open()

    def read(self) -> tuple[bool, Any | None]:
        if self._capture is None:
            raise RuntimeError("Video source is not open")

        ok, frame = self._capture.read()
        if ok:
            return True, frame

        if self.loop and self._cv2 is not None:
            self._capture.set(self._cv2.CAP_PROP_POS_FRAMES, 0)
            return self._capture.read()

        return False, None

    def close(self) -> None:
        if self._capture is not None:
            self._capture.release()
            self._capture = None

    def __enter__(self) -> "VideoSource":
        return self.open()

    def __exit__(self, _exc_type: object, _exc: object, _tb: object) -> None:
        self.close()
