"""UTC RTC synchronization and Asia/Seoul timestamp formatting."""

import time

import config


def is_time_valid(epoch=None):
    if epoch is None:
        epoch = time.time()
    try:
        return time.localtime(epoch)[0] >= 2024
    except Exception:
        return False


def sync_ntp(retries=3, retry_delay_ms=1000):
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
    if not is_time_valid(epoch):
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
