"""UTC RTC synchronization and Asia/Seoul timestamp formatting."""

import time

import config


_time_synchronized = False


def is_time_valid(epoch=None):
    if epoch is None:
        epoch = time.time()
    try:
        return time.localtime(epoch)[0] >= 2024
    except Exception:
        return False


def is_time_synchronized():
    """Return True only after NTP set the RTC during this boot."""

    return _time_synchronized and is_time_valid()


def sync_ntp(retries=3, retry_delay_ms=1000):
    global _time_synchronized

    try:
        import ntptime
    except ImportError:
        return False

    try:
        ntptime.host = config.NTP_HOST
    except Exception:
        pass

    last_error = None
    for _ in range(max(1, int(retries))):
        try:
            ntptime.settime()
            if not is_time_valid():
                raise RuntimeError("NTP_RETURNED_INVALID_TIME")
            _time_synchronized = True
            print("[INFO] ntp_sync_succeeded")
            return True
        except Exception as error:
            last_error = error
            time.sleep_ms(retry_delay_ms)
    if last_error:
        print("[ERROR] ntp_sync_failed reason=%s" % last_error)
    return False


def local_time_tuple(epoch=None, offset_seconds=None):
    if epoch is None:
        epoch = time.time()
    if offset_seconds is None:
        offset_seconds = config.TIMEZONE_OFFSET_SECONDS
    return time.localtime(epoch + int(offset_seconds))


def iso8601_kst(epoch=None):
    if epoch is None:
        if not is_time_synchronized():
            return None
        epoch = time.time()
    elif not is_time_valid(epoch):
        return None
    current = local_time_tuple(epoch)
    return "%04d-%02d-%02dT%02d:%02d:%02d+09:00" % (
        current[0],
        current[1],
        current[2],
        current[3],
        current[4],
        current[5],
    )


def parse_iso8601_epoch(value):
    """Parse YYYY-MM-DDTHH:MM:SSZ or a numeric UTC offset."""

    if not value or not isinstance(value, str):
        raise ValueError("ISO-8601 string is required")

    text = value.strip()
    timezone_offset = 0
    if text.endswith("Z"):
        text = text[:-1]
    elif (
        len(text) >= 6
        and text[-6] in ("+", "-")
        and text[-3] == ":"
    ):
        sign = 1 if text[-6] == "+" else -1
        timezone_offset = sign * (
            int(text[-5:-3]) * 3600
            + int(text[-2:]) * 60
        )
        text = text[:-6]

    if "." in text:
        text = text.split(".", 1)[0]
    if len(text) != 19 or text[10] != "T":
        raise ValueError("unsupported ISO-8601 format")

    parts = (
        int(text[0:4]),
        int(text[5:7]),
        int(text[8:10]),
        int(text[11:13]),
        int(text[14:16]),
        int(text[17:19]),
        0,
        0,
    )
    try:
        epoch = time.mktime(parts)
    except TypeError:
        epoch = time.mktime(parts + (0,))
    return int(epoch) - timezone_offset


def is_expired(expires_at, now_epoch=None):
    if not expires_at:
        return False
    if now_epoch is None:
        if not is_time_synchronized():
            raise RuntimeError("TIME_NOT_SYNCHRONIZED")
        now_epoch = time.time()
    elif not is_time_valid(now_epoch):
        raise RuntimeError("TIME_NOT_SYNCHRONIZED")
    return int(now_epoch) > parse_iso8601_epoch(expires_at)
