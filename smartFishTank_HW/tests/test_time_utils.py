"""UTC synchronization and KST timestamp contract tests."""

import contextlib
import io
import sys
import unittest

import time_utils


class FakeTime:
    def __init__(self):
        self.epoch = 1_000

    def time(self):
        return self.epoch

    def localtime(self, epoch):
        if epoch == self.epoch:
            return (2026, 8, 3, 6, 0, 0, 0, 0)
        if epoch == self.epoch + 9 * 60 * 60:
            return (2026, 8, 3, 15, 0, 0, 0, 0)
        raise AssertionError("unexpected epoch: %r" % (epoch,))

    def sleep_ms(self, _milliseconds):
        return None


class FakeNTP:
    host = None

    @staticmethod
    def settime():
        return None


class FailingNTP:
    host = None

    @staticmethod
    def settime():
        raise OSError(110, "ETIMEDOUT")


class TimeUtilsTest(unittest.TestCase):
    def setUp(self):
        self.real_time = time_utils.time
        self.real_ntptime = sys.modules.get("ntptime")
        self.fake_time = FakeTime()
        time_utils.time = self.fake_time
        time_utils._time_synchronized = False
        sys.modules["ntptime"] = FakeNTP

    def tearDown(self):
        time_utils.time = self.real_time
        time_utils._time_synchronized = False
        if self.real_ntptime is None:
            sys.modules.pop("ntptime", None)
        else:
            sys.modules["ntptime"] = self.real_ntptime

    def test_timestamp_is_null_until_ntp_succeeds(self):
        self.assertFalse(time_utils.is_time_synchronized())
        self.assertIsNone(time_utils.iso8601_kst())

    def test_ntp_sync_marks_clock_ready_and_formats_kst_once(self):
        output = io.StringIO()
        with contextlib.redirect_stdout(output):
            self.assertTrue(time_utils.sync_ntp(retries=1))

        self.assertTrue(time_utils.is_time_synchronized())
        self.assertEqual(
            time_utils.iso8601_kst(),
            "2026-08-03T15:00:00+09:00",
        )
        self.assertIn("ntp_sync_succeeded", output.getvalue())

    def test_ntp_timeout_does_not_expose_stale_rtc_time(self):
        sys.modules["ntptime"] = FailingNTP
        output = io.StringIO()
        with contextlib.redirect_stdout(output):
            self.assertFalse(time_utils.sync_ntp(retries=1))

        self.assertFalse(time_utils.is_time_synchronized())
        self.assertIsNone(time_utils.iso8601_kst())
        self.assertIn("ntp_sync_failed", output.getvalue())


if __name__ == "__main__":
    unittest.main()
