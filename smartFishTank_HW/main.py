"""Smart Fish Tank sensing-only firmware entry point."""

import gc
import time

try:
    import ujson as json
except ImportError:
    import json

import config
import secrets
import topics
from mqtt_client import ManagedMQTT, WiFiManager, default_client_id
from sensors import SensorManager
from time_utils import iso8601_kst, is_time_valid, sync_ntp


def _log(level, event, **fields):
    parts = ["[%s]" % level, event]
    for key in sorted(fields):
        parts.append("%s=%s" % (key, fields[key]))
    print(" ".join(parts))


def _required(name):
    value = getattr(secrets, name, None)
    if value is None or str(value).strip() in ("", "CHANGE_ME"):
        raise RuntimeError("Edit secrets.py: %s is not configured" % name)
    return value


def _due(now, previous, interval):
    return time.ticks_diff(now, previous) >= int(interval)


def _telemetry_publish_policy():
    qos = int(config.TELEMETRY_QOS)
    retain = bool(config.TELEMETRY_RETAIN)
    if qos != 1:
        raise RuntimeError("telemetry must use MQTT QoS 1")
    if not retain:
        raise RuntimeError("telemetry must be retained")
    return qos, retain


def _valid_value(sensor, field="value", require_calibrated=False):
    if not sensor or not sensor.get("valid"):
        return None
    if require_calibrated and not sensor.get("calibrated"):
        return None
    return sensor.get(field)


def _level_value(level):
    if not level or not level.get("valid"):
        return None
    detected = level.get("detected")
    if detected is not True and detected is not False:
        return None
    return detected


def _confirmed_ammonia(ammonia):
    if not ammonia:
        return None
    if not ammonia.get("valid") or not ammonia.get("calibrated"):
        return None
    if not ammonia.get("confirmed"):
        return None
    if ammonia.get("classificationStatus") != "CLASSIFIED":
        return None
    stage = ammonia.get("stage")
    if stage not in ("SAFE", "ALERT", "ALARM", "TOXIC"):
        return None
    return stage


def _has_exact_fields(value, expected_fields):
    return (
        isinstance(value, dict)
        and len(value) == len(expected_fields)
        and all(name in value for name in expected_fields)
    )


def _validate_compact_payload(payload):
    if not _has_exact_fields(payload, topics.TELEMETRY_FIELDS):
        raise ValueError("unexpected telemetry payload fields")
    if not _has_exact_fields(
        payload.get("waterLevel"),
        topics.WATER_LEVEL_FIELDS,
    ):
        raise ValueError("unexpected water-level payload fields")
    return payload


def _sensor_health(sensor_values):
    levels = sensor_values.get("waterLevel", {})
    return {
        "temperature": bool(
            sensor_values.get("temperature", {}).get("valid")
        ),
        "ph": bool(sensor_values.get("ph", {}).get("valid")),
        "ammonia": bool(
            sensor_values.get("ammoniaColor", {}).get("valid")
        ),
        "waterLevel": all(
            bool(levels.get(name, {}).get("valid"))
            for name in (
                "tankNormal",
                "tankAbnormal",
                "freshwaterAvailable",
            )
        ),
        "ina3221": bool(
            sensor_values.get("ina3221", {}).get("connected")
            and sensor_values.get("ina3221", {}).get("readSuccess")
        ),
    }


def _empty_sensor_values(error):
    unavailable = str(error)
    return {
        "temperature": {
            "value": None,
            "valid": False,
            "error": unavailable,
        },
        "ph": {
            "value": None,
            "valid": False,
            "calibrated": False,
            "error": unavailable,
        },
        "waterLevel": {
            name: {
                "detected": None,
                "valid": False,
                "error": unavailable,
            }
            for name in (
                "tankNormal",
                "tankAbnormal",
                "freshwaterAvailable",
            )
        },
        "ammoniaColor": {
            "stage": None,
            "valid": False,
            "calibrated": False,
            "confirmed": False,
            "error": unavailable,
        },
        "ina3221": {
            "connected": False,
            "readSuccess": False,
            "address": "0x%02X" % config.INA3221_ADDRESS,
            "channels": [],
            "error": unavailable,
        },
        "errors": [
            {
                "source": "SENSORS",
                "code": "READ_ALL_FAILED",
                "message": unavailable,
            }
        ],
    }


class SmartFishTankApplication:
    def __init__(self):
        self.sequence = 0
        (
            self.telemetry_qos,
            self.telemetry_retain,
        ) = _telemetry_publish_policy()
        self.sensor_manager = SensorManager()

        self.wifi = WiFiManager(
            _required("WIFI_SSID"),
            _required("WIFI_PASSWORD"),
            hostname="sft-pico2w",
        )
        self.mqtt = ManagedMQTT(
            wifi=self.wifi,
            server=_required("MQTT_HOST"),
            port=getattr(secrets, "MQTT_PORT", 1883),
            client_id=default_client_id("sft-pico2w"),
            username=getattr(secrets, "MQTT_USERNAME", None),
            password=_required("MQTT_PASSWORD"),
            keepalive=config.MQTT_KEEPALIVE_SECONDS,
            socket_timeout=config.MQTT_SOCKET_TIMEOUT_SECONDS,
            ping_timeout=config.MQTT_PING_TIMEOUT_SECONDS,
            qos1_retry_limit=config.MQTT_QOS1_RETRY_LIMIT,
            use_tls=getattr(secrets, "MQTT_USE_TLS", False),
            tls_verify=getattr(secrets, "MQTT_TLS_VERIFY", True),
            ca_file=getattr(secrets, "MQTT_CA_FILE", None),
            client_cert=getattr(secrets, "MQTT_CLIENT_CERT", None),
            client_key=getattr(secrets, "MQTT_CLIENT_KEY", None),
            reconnect_min_ms=config.MQTT_RECONNECT_MIN_MS,
            reconnect_max_ms=config.MQTT_RECONNECT_MAX_MS,
            wifi_connect_timeout_ms=config.WIFI_CONNECT_TIMEOUT_MS,
        )

    def _build_compact_payload(self, sensor_values):
        self.sequence += 1
        levels = sensor_values.get("waterLevel", {})
        payload = {
            "sequence": self.sequence,
            "measuredAt": iso8601_kst(),
            "temperature": _valid_value(sensor_values.get("temperature")),
            "ph": _valid_value(
                sensor_values.get("ph"),
                require_calibrated=True,
            ),
            "waterLevel": {
                "tankNormal": _level_value(levels.get("tankNormal")),
                "tankAbnormal": _level_value(levels.get("tankAbnormal")),
                "freshwaterAvailable": _level_value(
                    levels.get("freshwaterAvailable")
                ),
            },
            "ammonia": _confirmed_ammonia(
                sensor_values.get("ammoniaColor")
            ),
        }
        return _validate_compact_payload(payload)

    def run(self):
        _log(
            "INFO",
            "firmware_started",
            firmware=config.PROJECT_VERSION,
            mode="sensing-only",
            telemetryQos=self.telemetry_qos,
            telemetryRetain=self.telemetry_retain,
        )

        last_publish = time.ticks_add(
            time.ticks_ms(), -config.TELEMETRY_INTERVAL_MS
        )
        last_ntp_attempt = time.ticks_add(
            time.ticks_ms(), -config.NTP_RETRY_INTERVAL_MS
        )
        last_ntp_success = 0
        last_gc = time.ticks_ms()

        while True:
            now = time.ticks_ms()
            self.sensor_manager.tick()
            self.mqtt.loop()

            if _due(now, last_publish, config.TELEMETRY_INTERVAL_MS):
                last_publish = now
                try:
                    sensor_values = self.sensor_manager.read_all()
                except Exception as error:
                    sensor_values = _empty_sensor_values(error)
                    _log(
                        "ERROR",
                        "sensor_read_failed",
                        reason=error,
                    )
                payload = self._build_compact_payload(sensor_values)
                health = _sensor_health(sensor_values)
                _log(
                    (
                        "WARNING"
                        if sensor_values.get("errors")
                        else "INFO"
                    ),
                    "sensor_measurement_completed",
                    ammonia=health["ammonia"],
                    errorCount=len(sensor_values.get("errors", [])),
                    ina3221=health["ina3221"],
                    ph=health["ph"],
                    sequence=payload["sequence"],
                    temperature=health["temperature"],
                    waterLevel=health["waterLevel"],
                )

                if config.DEBUG_PRINT_TELEMETRY:
                    _log(
                        "DEBUG",
                        "telemetry_payload",
                        payload=json.dumps(payload),
                    )

                published = self.mqtt.publish_json(
                    topics.TELEMETRY,
                    payload,
                    qos=self.telemetry_qos,
                    retain=self.telemetry_retain,
                )
                if published:
                    _log(
                        "INFO",
                        "mqtt_publish_succeeded",
                        sequence=payload["sequence"],
                        topic=topics.TELEMETRY,
                    )
                else:
                    _log(
                        "ERROR",
                        "mqtt_publish_failed",
                        failureCount=self.mqtt.publish_failures,
                        reason=self.mqtt.last_publish_error,
                        sequence=payload["sequence"],
                        topic=topics.TELEMETRY,
                    )

            if self.wifi.is_connected():
                ntp_due = (
                    (
                        not is_time_valid()
                        and _due(
                            now,
                            last_ntp_attempt,
                            config.NTP_RETRY_INTERVAL_MS,
                        )
                    )
                    or (
                        is_time_valid()
                        and _due(
                            now,
                            last_ntp_success,
                            config.NTP_RESYNC_INTERVAL_MS,
                        )
                    )
                )
                if ntp_due:
                    last_ntp_attempt = now
                    if sync_ntp(retries=2):
                        last_ntp_success = now

            if _due(now, last_gc, config.GC_INTERVAL_MS):
                last_gc = now
                gc.collect()

            time.sleep_ms(config.MAIN_LOOP_SLEEP_MS)


try:
    SmartFishTankApplication().run()
except KeyboardInterrupt:
    _log("INFO", "firmware_stopped", reason="keyboard_interrupt")
except Exception as error:
    _log("ERROR", "firmware_failed", reason=error)
    raise
