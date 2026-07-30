import unittest

from app.vision.video_source import (
    _opencv_source,
    is_reconnectable_source,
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


if __name__ == "__main__":
    unittest.main()
