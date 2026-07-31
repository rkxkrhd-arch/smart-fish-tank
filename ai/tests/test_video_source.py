import sys
import threading
from types import SimpleNamespace
import unittest
from unittest.mock import patch

from app.vision.video_source import (
    VideoSource,
    _opencv_source,
    is_reconnectable_source,
)


class FakeCapture:
    def __init__(self, frames: tuple[object, ...]) -> None:
        self.frames = frames
        self.read_count = 0
        self.released = False
        self.frames_consumed = threading.Event()
        self.release_requested = threading.Event()

    def isOpened(self) -> bool:
        return True

    def set(self, _property: int, _value: object) -> bool:
        return True

    def read(self) -> tuple[bool, object | None]:
        if self.read_count < len(self.frames):
            frame = self.frames[self.read_count]
            self.read_count += 1
            if self.read_count == len(self.frames):
                self.frames_consumed.set()
            return True, frame

        self.release_requested.wait(timeout=1.0)
        return False, None

    def release(self) -> None:
        self.released = True
        self.release_requested.set()


def fake_cv2(capture: FakeCapture) -> SimpleNamespace:
    return SimpleNamespace(
        VideoCapture=lambda _source: capture,
        CAP_PROP_FRAME_WIDTH=1,
        CAP_PROP_FRAME_HEIGHT=2,
        CAP_PROP_BUFFERSIZE=3,
        CAP_PROP_POS_FRAMES=4,
    )


class VideoSourceTest(unittest.TestCase):
    def test_converts_numeric_camera_index(self) -> None:
        self.assertEqual(_opencv_source("0"), 0)
        self.assertEqual(_opencv_source(" 2 "), 2)

    def test_recognizes_live_sources_as_reconnectable(self) -> None:
        live_sources = (
            "0",
            "/dev/video0",
            "rtsp://example.test/aquarium",
            "https://example.test/live.m3u8",
        )

        for source in live_sources:
            with self.subTest(source=source):
                self.assertTrue(is_reconnectable_source(source))

    def test_recognizes_local_video_as_finite(self) -> None:
        self.assertFalse(is_reconnectable_source("input/clownfish.mp4"))
        self.assertFalse(is_reconnectable_source("C:/videos/clownfish.avi"))

    def test_live_source_continuously_keeps_latest_frame(self) -> None:
        capture = FakeCapture(("frame-1", "frame-2", "frame-3"))
        with patch.dict(sys.modules, {"cv2": fake_cv2(capture)}):
            source = VideoSource(
                "rtsp://example.test/aquarium",
                frame_wait_timeout_seconds=0.2,
            ).open()
            try:
                self.assertTrue(capture.frames_consumed.wait(timeout=0.5))

                ok, frame = source.read()

                self.assertTrue(ok)
                self.assertEqual(frame, "frame-3")
                self.assertEqual(capture.read_count, 3)
            finally:
                source.close()

        self.assertTrue(capture.released)

    def test_file_source_remains_synchronous(self) -> None:
        capture = FakeCapture(("frame-1",))
        with patch.dict(sys.modules, {"cv2": fake_cv2(capture)}):
            with VideoSource("input/clownfish.mp4") as source:
                self.assertEqual(capture.read_count, 0)

                ok, frame = source.read()

                self.assertTrue(ok)
                self.assertEqual(frame, "frame-1")
                self.assertEqual(capture.read_count, 1)


if __name__ == "__main__":
    unittest.main()
