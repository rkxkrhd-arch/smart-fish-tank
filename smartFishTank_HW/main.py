"""Smart Fish Tank sensing, automatic-control and feeder firmware.

Both actuator groups have independent DRY RUN switches. When enabled, sensor
and MQTT flows remain active while GPIO, PCA9685 and servo output are replaced
with explicit simulation logs.
"""

import gc
import time

try:
    import ujson as json
except ImportError:
    import json

import config
import secrets
import topics
from auto_control_runtime import AutoControlRuntime
from calibration import load_calibration
from device_controller import DeviceController
from feeder import FeederController
from mqtt_client import ManagedMQTT, WiFiManager, default_client_id
from scheduler import FeederScheduler
from sensors import SensorManager
from storage import CriticalOutbox, ProcessedCommandStore
from time_utils import (
    is_expired,
    is_time_valid,
    iso8601_kst,
    sync_ntp,
)


def _log(level, event, **fields):
    parts = ["[%s]" % level, event]
    for key in sorted(fields):
        parts.append("%s=%s" % (key, fields[key]))
    print(" ".join(parts))


def _required(name):
    value = getattr(secrets, name, None)
    if value is None or str(value).strip() in ("", "CHANGE_ME"):
        raise RuntimeError(
            "Edit secrets.py: %s is not configured" % name
        )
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
        self.incoming_messages = []
        self.just_connected = False
        self.last_sensor_values = None

        self.sensor_manager = SensorManager()
        self.calibration = load_calibration()

        self.device_controller = DeviceController(
            dry_run=config.DEVICE_DRY_RUN,
            pins={
                "cooler": config.PIN_COOLER,
                "air": config.PIN_AIR,
                "waterPump": config.PIN_WATER_PUMP,
            },
            active_high=config.DEVICE_OUTPUT_ACTIVE_HIGH,
            water_pump_max_run_ms=config.WATER_PUMP_MAX_RUN_MS,
        )
        self.auto_control = AutoControlRuntime(
            publish_json=self._publish_json,
            controller=self.device_controller,
            config_path=config.CONTROL_CONFIG_FILE,
        )

        self.pca = self._init_pca9685()
        self.feeder = FeederController(
            self.pca,
            enabled=config.FEEDER_ENABLED,
            dry_run=config.FEEDER_DRY_RUN,
        )
        self.scheduler = FeederScheduler()
        self.processed = ProcessedCommandStore(
            config.PROCESSED_COMMANDS_FILE,
            config.PROCESSED_COMMAND_LIMIT,
        )
        self.outbox = CriticalOutbox(
            config.CRITICAL_OUTBOX_FILE,
            config.CRITICAL_OUTBOX_LIMIT,
        )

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
        self.mqtt.set_callback(self._mqtt_callback)
        self.mqtt.set_connected_callback(self._on_mqtt_connected)
        for topic, qos in topics.CONTROL_SUBSCRIPTIONS:
            self.mqtt.add_subscription(topic, qos)

        self._sync_feeder_interlock()
        self._recover_interrupted_commands()

    def _init_pca9685(self):
        if config.FEEDER_DRY_RUN:
            _log(
                "INFO",
                "feeder_hardware_skipped",
                reason="FEEDER_DRY_RUN",
            )
            return None

        try:
            from machine import I2C, Pin
            from drivers.pca9685 import PCA9685

            i2c = I2C(
                1,
                sda=Pin(config.PIN_I2C1_SDA),
                scl=Pin(config.PIN_I2C1_SCL),
                freq=config.I2C1_FREQUENCY,
            )
            addresses = i2c.scan()
            _log(
                "INFO",
                "feeder_i2c_scan",
                addresses=",".join(
                    "0x%02X" % value
                    for value in addresses
                ),
            )
            if config.PCA9685_ADDRESS not in addresses:
                _log(
                    "ERROR",
                    "pca9685_not_found",
                    address="0x%02X" % config.PCA9685_ADDRESS,
                )
                return None
            pca = PCA9685(
                i2c,
                config.PCA9685_ADDRESS,
                frequency=config.PCA9685_FREQUENCY_HZ,
            )
            pca.channel_off(config.FEEDER_CHANNEL)
            _log(
                "INFO",
                "pca9685_ready",
                address="0x%02X" % config.PCA9685_ADDRESS,
                channel=config.FEEDER_CHANNEL,
            )
            return pca
        except Exception as error:
            _log(
                "ERROR",
                "pca9685_initialization_failed",
                reason=error,
            )
            return None

    def _mqtt_callback(
        self,
        topic,
        message,
        retained,
        qos,
        duplicate,
    ):
        if (
            len(self.incoming_messages)
            >= config.MQTT_INCOMING_QUEUE_LIMIT
        ):
            dropped = self.incoming_messages.pop(0)
            _log(
                "WARNING",
                "mqtt_command_queue_overflow",
                droppedTopic=dropped[0],
            )
        self.incoming_messages.append(
            (
                topic,
                message,
                bool(retained),
                int(qos),
                bool(duplicate),
            )
        )

    def _on_mqtt_connected(self):
        self.just_connected = True

    def _build_compact_payload(self, sensor_values):
        self.sequence += 1
        levels = sensor_values.get("waterLevel", {})
        payload = {
            "sequence": self.sequence,
            "measuredAt": iso8601_kst(),
            "temperature": _valid_value(
                sensor_values.get("temperature")
            ),
            "ph": _valid_value(
                sensor_values.get("ph"),
                require_calibrated=True,
            ),
            "waterLevel": {
                "tankNormal": _level_value(
                    levels.get("tankNormal")
                ),
                "tankAbnormal": _level_value(
                    levels.get("tankAbnormal")
                ),
                "freshwaterAvailable": _level_value(
                    levels.get("freshwaterAvailable")
                ),
            },
            "ammonia": _confirmed_ammonia(
                sensor_values.get("ammoniaColor")
            ),
        }
        return _validate_compact_payload(payload)

    def _publish_json(self, topic, payload, qos=1, retain=False):
        mqtt = getattr(self, "mqtt", None)
        if mqtt is None:
            return False
        return mqtt.publish_json(
            topic,
            payload,
            qos=qos,
            retain=retain,
        )

    def _critical_publish(
        self,
        topic,
        payload,
        qos=1,
        retain=False,
    ):
        if self._publish_json(
            topic,
            payload,
            qos=qos,
            retain=retain,
        ):
            return True
        try:
            self.outbox.enqueue(
                topic,
                payload,
                qos=qos,
                retain=retain,
            )
        except Exception as error:
            _log(
                "ERROR",
                "critical_outbox_enqueue_failed",
                reason=error,
            )
        return False

    def _feeder_duration_ms(self, payload):
        duration = payload.get("durationMs")
        target_grams = payload.get(
            "targetGrams",
            payload.get("amountGrams"),
        )
        if duration is not None:
            duration = int(duration)
        elif target_grams is not None:
            target_grams = float(target_grams)
            if target_grams <= 0:
                raise ValueError(
                    "targetGrams must be greater than zero"
                )
            rate = float(
                self.calibration.get("feeder", {}).get(
                    "gramsPerSecond",
                    config.FEEDER_GRAMS_PER_SECOND_DEFAULT,
                )
            )
            if rate <= 0:
                raise ValueError(
                    "feeder gramsPerSecond must be greater than zero"
                )
            duration = int(
                round(target_grams / rate * 1000.0)
            )
        else:
            raise ValueError(
                "durationMs or targetGrams is required"
            )

        if (
            duration < config.FEEDER_MIN_DURATION_MS
            or duration > config.FEEDER_MAX_DURATION_MS
        ):
            raise ValueError(
                "durationMs is outside %d..%d"
                % (
                    config.FEEDER_MIN_DURATION_MS,
                    config.FEEDER_MAX_DURATION_MS,
                )
            )
        return duration

    def _result_payload(
        self,
        metadata,
        status,
        reason=None,
        result=None,
    ):
        return {
            "commandId": metadata.get("commandId"),
            "source": metadata.get("source", "MANUAL"),
            "scheduleId": metadata.get("scheduleId"),
            "status": status,
            "reason": reason,
            "targetGrams": metadata.get("targetGrams"),
            "durationMs": metadata.get("durationMs"),
            "result": result,
            "dryRun": config.FEEDER_DRY_RUN,
            "simulated": config.FEEDER_DRY_RUN,
            "reportedAt": iso8601_kst(),
        }

    def _publish_feeder_result(
        self,
        metadata,
        status,
        reason=None,
        result=None,
    ):
        payload = self._result_payload(
            metadata,
            status,
            reason,
            result,
        )
        self._critical_publish(
            topics.FEEDER_RESULT,
            payload,
            qos=1,
            retain=False,
        )
        return payload

    def _feeder_status_payload(self, reason=None):
        state = self.feeder.state()
        if not config.FEEDER_ENABLED:
            status = "DISABLED"
        elif state.get("busy"):
            status = "FEEDING"
        elif state.get("interlockReason"):
            status = "INTERLOCKED"
            reason = reason or state.get("interlockReason")
        elif not config.FEEDER_DRY_RUN and self.pca is None:
            status = "ERROR"
            reason = reason or "PCA9685_NOT_FOUND"
        else:
            status = "IDLE"

        return {
            "status": status,
            "reason": reason,
            "busy": bool(state.get("busy")),
            "phase": state.get("phase"),
            "activeCommandId": state.get("activeCommandId"),
            "interlockReason": state.get("interlockReason"),
            "pca9685Connected": self.pca is not None,
            "dryRun": config.FEEDER_DRY_RUN,
            "simulated": config.FEEDER_DRY_RUN,
            "scheduleConfigVersion": self.scheduler.version,
            "enabledScheduleCount": self.scheduler.enabled_count(),
            "reportedAt": iso8601_kst(),
        }

    def _publish_feeder_status(self, reason=None):
        return self._publish_json(
            topics.FEEDER_STATUS,
            self._feeder_status_payload(reason),
            qos=1,
            retain=True,
        )

    def _reject_command(self, metadata, reason):
        result = self._publish_feeder_result(
            metadata,
            "REJECTED",
            reason,
        )
        command_id = metadata.get("commandId")
        if command_id:
            self.processed.put(
                command_id,
                "REJECTED",
                result,
            )
        self._publish_feeder_status(reason)
        _log(
            "WARNING",
            "feeder_command_rejected",
            commandId=command_id,
            reason=reason,
        )
        return False, reason

    def _start_feeding(
        self,
        payload,
        source_override=None,
        schedule_id_override=None,
        retained=False,
    ):
        command_id = str(
            payload.get("commandId", "")
        ).strip()
        source = source_override or str(
            payload.get("source", "MANUAL")
        )
        schedule_id = (
            schedule_id_override
            or payload.get("scheduleId")
        )
        metadata = {
            "commandId": command_id,
            "source": source,
            "scheduleId": schedule_id,
            "targetGrams": payload.get(
                "targetGrams",
                payload.get("amountGrams"),
            ),
            "durationMs": payload.get("durationMs"),
        }

        if not command_id:
            return self._reject_command(
                metadata,
                "COMMAND_ID_REQUIRED",
            )
        existing = self.processed.get(command_id)
        if existing is not None:
            previous = existing.get("payload") or metadata
            self._publish_feeder_result(
                previous,
                "DUPLICATE",
                "COMMAND_ID_ALREADY_PROCESSED",
            )
            return False, "DUPLICATE"
        if retained:
            return self._reject_command(
                metadata,
                "RETAINED_COMMAND_NOT_ALLOWED",
            )

        expires_at = payload.get("expiresAt")
        if expires_at:
            try:
                if is_expired(expires_at):
                    return self._reject_command(
                        metadata,
                        "COMMAND_EXPIRED",
                    )
            except RuntimeError as error:
                return self._reject_command(metadata, str(error))
            except Exception:
                return self._reject_command(
                    metadata,
                    "INVALID_EXPIRES_AT",
                )

        try:
            duration_ms = self._feeder_duration_ms(payload)
        except Exception as error:
            return self._reject_command(
                metadata,
                "INVALID_DURATION:%s" % error,
            )
        metadata["durationMs"] = duration_ms

        if self.feeder.busy:
            if source == "SCHEDULE":
                return False, "FEEDER_BUSY"
            return self._reject_command(
                metadata,
                "FEEDER_BUSY",
            )

        accepted, reason = self.feeder.start(
            duration_ms,
            metadata,
        )
        if not accepted:
            return self._reject_command(metadata, reason)

        self.processed.put(
            command_id,
            "PENDING",
            metadata,
        )
        self._publish_feeder_result(
            metadata,
            "ACCEPTED",
            result={"durationMs": duration_ms},
        )
        self._publish_feeder_status()
        _log(
            "INFO",
            "feeder_command_accepted",
            commandId=command_id,
            dryRun=config.FEEDER_DRY_RUN,
            durationMs=duration_ms,
            source=source,
        )
        return True, "STARTED"

    def _handle_stop_command(self, payload, retained=False):
        command_id = str(
            payload.get("commandId", "")
        ).strip()
        metadata = {
            "commandId": command_id,
            "source": str(payload.get("source", "MANUAL")),
            "scheduleId": None,
            "targetGrams": None,
            "durationMs": None,
        }
        if not command_id:
            return self._reject_command(
                metadata,
                "COMMAND_ID_REQUIRED",
            )
        if self.processed.get(command_id) is not None:
            self._publish_feeder_result(
                metadata,
                "DUPLICATE",
                "COMMAND_ID_ALREADY_PROCESSED",
            )
            return False
        if retained:
            self._reject_command(
                metadata,
                "RETAINED_COMMAND_NOT_ALLOWED",
            )
            return False
        if not self.feeder.busy:
            self._reject_command(
                metadata,
                "FEEDER_NOT_RUNNING",
            )
            return False

        self.feeder.stop("REMOTE_STOP")
        result = self._publish_feeder_result(
            metadata,
            "SUCCESS",
            result={"stopped": True},
        )
        self.processed.put(
            command_id,
            "SUCCESS",
            result,
        )
        self._publish_feeder_status()
        return True

    def _handle_feeder_command(self, payload, retained=False):
        action = str(
            payload.get("action", "FEED")
        ).upper()
        if action in ("FEED", "START"):
            self._start_feeding(
                payload,
                retained=retained,
            )
        elif action == "STOP":
            self._handle_stop_command(
                payload,
                retained=retained,
            )
        else:
            metadata = {
                "commandId": str(
                    payload.get("commandId", "")
                ).strip(),
                "source": str(
                    payload.get("source", "MANUAL")
                ),
                "scheduleId": None,
                "targetGrams": payload.get("targetGrams"),
                "durationMs": payload.get("durationMs"),
            }
            self._reject_command(
                metadata,
                "UNKNOWN_ACTION",
            )

    def _handle_schedule_config(self, payload):
        metadata = {
            "commandId": "feeder-schedule-config:invalid",
            "source": "CONFIG",
            "scheduleId": None,
            "targetGrams": None,
            "durationMs": None,
        }
        try:
            version = int(
                payload.get("configVersion", 0) or 0
            )
            command_id = (
                "feeder-schedule-config:%d" % version
            )
            metadata["commandId"] = command_id
            applied, reason = self.scheduler.update(payload)
            status = "SUCCESS" if applied else "DUPLICATE"
            result = self._publish_feeder_result(
                metadata,
                status,
                None if applied else reason,
                result={
                    "configVersion": self.scheduler.version,
                    "enabledScheduleCount": (
                        self.scheduler.enabled_count()
                    ),
                },
            )
            self.processed.put(
                command_id,
                status,
                result,
            )
            self._publish_feeder_status()
        except Exception as error:
            self._reject_command(
                metadata,
                "INVALID_SCHEDULE_CONFIG:%s" % error,
            )

    def _handle_control_config(self, payload):
        try:
            changed = self.auto_control.apply_config(payload)
            self._sync_feeder_interlock()
            _log(
                "INFO",
                "auto_control_config_applied",
                changed=",".join(changed) if changed else "none",
                settings=json.dumps(
                    self.auto_control.config.snapshot()
                ),
            )
        except Exception as error:
            _log(
                "ERROR",
                "auto_control_config_rejected",
                reason=error,
            )

    def _handle_incoming_message(self, item):
        (
            topic_bytes,
            message_bytes,
            retained,
            _qos,
            _duplicate,
        ) = item
        try:
            topic = (
                topic_bytes.decode("utf-8")
                if isinstance(topic_bytes, bytes)
                else str(topic_bytes)
            )
            message = (
                message_bytes.decode("utf-8")
                if isinstance(message_bytes, bytes)
                else str(message_bytes)
            )
            payload = json.loads(message)
            if not isinstance(payload, dict):
                raise ValueError(
                    "payload must be a JSON object"
                )
        except Exception as error:
            _log(
                "ERROR",
                "mqtt_command_payload_invalid",
                reason=error,
            )
            return

        if topic == topics.CONTROL_CONFIG:
            self._handle_control_config(payload)
        elif topic == topics.FEEDER_COMMAND:
            self._handle_feeder_command(
                payload,
                retained=retained,
            )
        elif topic == topics.FEEDER_SCHEDULE_CONFIG:
            self._handle_schedule_config(payload)

    def _run_scheduled_feeding(self, item, command_id):
        payload = {
            "commandId": command_id,
            "source": "SCHEDULE",
            "scheduleId": item.get("scheduleId"),
            "targetGrams": item.get("targetGrams"),
            "durationMs": item.get("durationMs"),
        }
        accepted, reason = self._start_feeding(
            payload,
            source_override="SCHEDULE",
            schedule_id_override=item.get("scheduleId"),
            retained=False,
        )
        return accepted or reason != "FEEDER_BUSY"

    def _process_feeder_events(self):
        status_changed = False
        for event in self.feeder.drain_events():
            event_name = event.get("event")
            _log(
                "INFO",
                "feeder_state_changed",
                commandId=event.get("commandId"),
                dryRun=event.get("dryRun"),
                event=event_name,
                reason=event.get("reason"),
            )
            if event_name in (
                "STARTED",
                "COMPLETED",
                "FAILED",
                "INTERLOCKED",
                "INTERLOCK_CLEARED",
            ):
                status_changed = True

            command_id = event.get("commandId")
            if (
                not command_id
                or event_name not in ("COMPLETED", "FAILED")
            ):
                continue
            existing = self.processed.get(command_id)
            if (
                existing
                and existing.get("status") != "PENDING"
            ):
                continue

            if event_name == "COMPLETED":
                result = self._publish_feeder_result(
                    event,
                    "SUCCESS",
                )
                self.processed.put(
                    command_id,
                    "SUCCESS",
                    result,
                )
            else:
                reason = (
                    event.get("reason")
                    or "FEEDER_FAILED"
                )
                result = self._publish_feeder_result(
                    event,
                    "FAILED",
                    reason,
                )
                self.processed.put(
                    command_id,
                    "FAILED",
                    result,
                )

        if status_changed:
            self._publish_feeder_status()

    def _sync_feeder_interlock(self):
        reason = self.auto_control.feeder_interlock()
        if self.feeder.set_interlock(reason):
            _log(
                "WARNING" if reason else "INFO",
                "feeder_interlock_changed",
                reason=reason,
            )

    def _evaluate_auto_control(self, payload, now_ms):
        decision = self.auto_control.evaluate_compact(
            payload,
            now_ms=now_ms,
        )
        self._sync_feeder_interlock()
        _log(
            "INFO",
            "auto_control_evaluated",
            air=decision["air"],
            cooler=decision["cooler"],
            deviceDryRun=config.DEVICE_DRY_RUN,
            feedLocks=",".join(
                self.auto_control.feed_lock_codes()
            )
            or "none",
            waterPump=decision["waterPump"],
        )

    def _recover_interrupted_commands(self):
        for item in list(self.processed.items):
            if item.get("status") != "PENDING":
                continue
            command_id = item.get("commandId")
            metadata = item.get("payload") or {
                "commandId": command_id,
                "source": "RECOVERY",
            }
            payload = self._result_payload(
                metadata,
                "FAILED",
                "CONTROLLER_RESTARTED_DURING_COMMAND",
            )
            self.processed.put(
                command_id,
                "FAILED",
                payload,
            )
            self.outbox.enqueue(
                topics.FEEDER_RESULT,
                payload,
                qos=1,
                retain=False,
            )

    def _read_sensors(self):
        try:
            return self.sensor_manager.read_all()
        except Exception as error:
            _log(
                "ERROR",
                "sensor_read_failed",
                reason=error,
            )
            return _empty_sensor_values(error)

    def _publish_telemetry(self, payload):
        published = self._publish_json(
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

    def run(self):
        _log(
            "INFO",
            "firmware_started",
            deviceDryRun=config.DEVICE_DRY_RUN,
            feederDryRun=config.FEEDER_DRY_RUN,
            firmware=config.PROJECT_VERSION,
            mode="sensing-auto-control-feeder",
            telemetryQos=self.telemetry_qos,
            telemetryRetain=self.telemetry_retain,
        )

        self.last_sensor_values = self._read_sensors()
        last_publish = time.ticks_add(
            time.ticks_ms(),
            -config.TELEMETRY_INTERVAL_MS,
        )
        last_feeder_status = time.ticks_add(
            time.ticks_ms(),
            -config.FEEDER_STATUS_INTERVAL_MS,
        )
        last_ntp_attempt = time.ticks_add(
            time.ticks_ms(),
            -config.NTP_RETRY_INTERVAL_MS,
        )
        last_ntp_success = 0
        last_gc = time.ticks_ms()
        last_outbox = time.ticks_ms()

        while True:
            now = time.ticks_ms()
            self.sensor_manager.tick()
            self.feeder.tick(now)
            self.auto_control.tick()

            network_safe = (
                config.FEEDER_DRY_RUN
                or not self.feeder.busy
            )
            self.mqtt.loop(allow_reconnect=network_safe)

            if self.just_connected:
                self.just_connected = False
                self._publish_feeder_status()
                self.auto_control.publish_current_states()
                try:
                    self.outbox.flush(
                        self._publish_json,
                        max_items=10,
                    )
                except Exception as error:
                    _log(
                        "ERROR",
                        "critical_outbox_flush_failed",
                        reason=error,
                    )

            while self.incoming_messages:
                self._handle_incoming_message(
                    self.incoming_messages.pop(0)
                )

            if is_time_valid():
                self.scheduler.tick(
                    self._run_scheduled_feeding
                )
            self._process_feeder_events()
            # A command handled above may have started or stopped a physical
            # feed, so recalculate before any potentially blocking operation.
            network_safe = (
                config.FEEDER_DRY_RUN
                or not self.feeder.busy
            )

            if _due(
                now,
                last_publish,
                config.TELEMETRY_INTERVAL_MS,
            ):
                last_publish = now
                if network_safe:
                    self.last_sensor_values = (
                        self._read_sensors()
                    )
                values = self.last_sensor_values or {}
                payload = self._build_compact_payload(values)
                health = _sensor_health(values)
                _log(
                    (
                        "WARNING"
                        if values.get("errors")
                        else "INFO"
                    ),
                    "sensor_measurement_completed",
                    ammonia=health["ammonia"],
                    errorCount=len(values.get("errors", [])),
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

                self._evaluate_auto_control(payload, now)
                self._publish_telemetry(payload)

            if _due(
                now,
                last_feeder_status,
                config.FEEDER_STATUS_INTERVAL_MS,
            ):
                last_feeder_status = now
                self._publish_feeder_status()

            if (
                self.mqtt.connected
                and network_safe
                and _due(now, last_outbox, 2_000)
            ):
                last_outbox = now
                try:
                    self.outbox.flush(
                        self._publish_json,
                        max_items=5,
                    )
                except Exception as error:
                    _log(
                        "ERROR",
                        "critical_outbox_flush_failed",
                        reason=error,
                    )

            if self.wifi.is_connected() and network_safe:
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

    def shutdown(self):
        try:
            self.feeder.stop("PROGRAM_EXIT")
        except Exception:
            pass
        try:
            self.auto_control.shutdown()
        except Exception:
            pass


application = None
try:
    application = SmartFishTankApplication()
    application.run()
except KeyboardInterrupt:
    _log(
        "INFO",
        "firmware_stopped",
        reason="keyboard_interrupt",
    )
except Exception as error:
    _log("ERROR", "firmware_failed", reason=error)
    raise
finally:
    if application is not None:
        application.shutdown()
