"""Smart Fish Tank sensing, automatic-control and feeder firmware.

MOSFET actuators and the feeder have independent DRY RUN switches so enabling
physical water-quality control never implicitly enables the SG90 servo.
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
from feeder import (
    FeederController,
    command_result_payload,
    parse_command_action,
)
from mqtt_client import ManagedMQTT, WiFiManager, default_client_id
from scheduler import FeederScheduler
from sensors import SensorManager
from storage import CriticalOutbox, ProcessedCommandStore
from time_utils import (
    is_expired,
    is_time_synchronized,
    iso8601_kst,
    sync_ntp,
)


def _log(level, event_name, **fields):
    parts = ["[%s]" % level, event_name]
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


def _wifi_password():
    value = getattr(secrets, "WIFI_PASSWORD", None)
    if value in (None, "", b""):
        return None
    text = (
        value.decode("utf-8")
        if isinstance(value, bytes)
        else str(value)
    )
    if text.strip() == "CHANGE_ME":
        raise RuntimeError(
            "Edit secrets.py: WIFI_PASSWORD is not configured"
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
    ph = sensor_values.get("ph", {})
    ammonia = sensor_values.get("ammoniaColor", {})
    ina3221 = sensor_values.get("ina3221", {})
    return {
        "temperature": bool(
            sensor_values.get("temperature", {}).get("valid")
        ),
        "ph": bool(
            ph.get("valid") and ph.get("calibrated")
        ),
        "ammonia": bool(
            ammonia.get("valid")
            and ammonia.get("calibrated")
            and ammonia.get("confirmed")
            and ammonia.get("classificationStatus") == "CLASSIFIED"
        ),
        "waterLevel": all(
            bool(levels.get(name, {}).get("valid"))
            for name in (
                "tankNormal",
                "tankAbnormal",
                "freshwaterAvailable",
            )
        ),
        "ina3221": (
            bool(
                ina3221.get("connected")
                and ina3221.get("readSuccess")
            )
            if config.INA_MEASUREMENT_CONFIGURED
            else "SKIPPED"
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
            "configured": bool(config.INA_MEASUREMENT_CONFIGURED),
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
        self.last_sensor_log_signature = None
        self.last_control_log_signature = None

        # Initialize every MOSFET output to its inactive level before sensor,
        # network or persisted-control setup can block or fail.
        self.device_controller = DeviceController(
            dry_run=config.DEVICE_DRY_RUN,
            pins={
                "cooler": config.PIN_COOLER,
                "air": config.PIN_AIR,
                "waterPump": config.PIN_WATER_PUMP,
            },
            active_high=config.DEVICE_OUTPUT_ACTIVE_HIGH,
            enabled=config.DEVICE_ENABLED,
            water_pump_max_run_ms=config.WATER_PUMP_MAX_RUN_MS,
        )
        self.sensor_manager = SensorManager()
        self.calibration = load_calibration()
        self.auto_control = AutoControlRuntime(
            publish_json=self._publish_json,
            controller=self.device_controller,
            config_path=config.CONTROL_CONFIG_FILE,
            load_saved_config=(
                config.CONTROL_CONFIG_LOAD_SAVED_ON_BOOT
            ),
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
            _wifi_password(),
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

    def _publish_feeder_result(
        self,
        metadata,
        success,
        reason=None,
    ):
        payload = command_result_payload(
            metadata.get("commandId"),
            success,
            reason=reason,
        )
        if metadata.get("source", "MANUAL") != "SCHEDULE":
            self._critical_publish(
                topics.FEEDER_RESULT,
                payload,
                qos=1,
                retain=False,
            )
        return payload

    def _reject_command(self, metadata, reason):
        result = self._publish_feeder_result(
            metadata,
            False,
            reason=reason,
        )
        command_id = metadata.get("commandId")
        if command_id:
            self.processed.put(
                command_id,
                "REJECTED",
                result,
            )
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
        retained=False,
    ):
        command_id = str(
            payload.get("commandId", "")
        ).strip()
        source = source_override or "MANUAL"
        metadata = {
            "commandId": command_id,
            "source": source,
            "targetGrams": None,
            "durationMs": None,
        }

        if not command_id:
            return self._reject_command(
                metadata,
                "COMMAND_ID_REQUIRED",
            )
        existing = self.processed.get(command_id)
        if existing is not None:
            self._publish_feeder_result(
                metadata,
                False,
                reason="COMMAND_ID_ALREADY_PROCESSED",
            )
            return False, "DUPLICATE"
        if retained:
            return self._reject_command(
                metadata,
                "RETAINED_COMMAND_NOT_ALLOWED",
            )

        schedule, schedule_error = self.scheduler.resolve_command(payload)
        if schedule_error:
            return self._reject_command(metadata, schedule_error)

        metadata["targetGrams"] = schedule.get("targetGrams")
        metadata["durationMs"] = schedule.get("durationMs")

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
            duration_ms = self._feeder_duration_ms(schedule)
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
            "source": "MANUAL",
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
                False,
                reason="COMMAND_ID_ALREADY_PROCESSED",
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

        stopped = self.feeder.stop("REMOTE_STOP")
        result = self._publish_feeder_result(
            metadata,
            stopped,
            reason=None if stopped else "SERVO_STOP_FAILED",
        )
        self.processed.put(
            command_id,
            "SUCCESS" if stopped else "FAILED",
            result,
        )
        return stopped

    def _handle_feeder_command(self, payload, retained=False):
        action, action_error = parse_command_action(payload)
        if action_error:
            metadata = {
                "commandId": str(
                    payload.get("commandId", "")
                ).strip(),
                "source": "MANUAL",
                "targetGrams": None,
                "durationMs": None,
            }
            self._reject_command(metadata, action_error)
        elif action == "FEED":
            self._start_feeding(
                payload,
                retained=retained,
            )
        elif action == "STOP":
            self._handle_stop_command(
                payload,
                retained=retained,
            )

    def _handle_schedule_config(self, payload):
        try:
            version = int(
                payload.get("configVersion", 0) or 0
            )
            applied, reason = self.scheduler.update(
                payload,
                duration_resolver=self._feeder_duration_ms,
            )
            _log(
                "INFO" if applied else "WARNING",
                "feeder_schedule_config_processed",
                applied=applied,
                configVersion=version,
                reason=reason,
            )
        except Exception as error:
            _log(
                "ERROR",
                "feeder_schedule_config_rejected",
                reason=error,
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

        try:
            if topic == topics.CONTROL_CONFIG:
                self._handle_control_config(payload)
            elif topic == topics.FEEDER_COMMAND:
                self._handle_feeder_command(
                    payload,
                    retained=retained,
                )
            elif topic == topics.FEEDER_SCHEDULE_CONFIG:
                self._handle_schedule_config(payload)
        except Exception as error:
            # Flash exhaustion or a damaged runtime file must not terminate
            # sensing. If a FEED started before persistence failed, stop it.
            if topic == topics.FEEDER_COMMAND and self.feeder.busy:
                self.feeder.stop("COMMAND_PROCESSING_FAILED")
            _log(
                "ERROR",
                "mqtt_command_processing_failed",
                reason=error,
                topic=topic,
            )

    def _run_scheduled_feeding(self, item, command_id):
        payload = {
            "commandId": command_id,
            "source": "SCHEDULE",
        }
        accepted, reason = self._start_feeding(
            payload,
            source_override="SCHEDULE",
            retained=False,
        )
        if not accepted:
            _log(
                "WARNING",
                "scheduled_feeding_skipped",
                commandId=command_id,
                reason=reason,
            )
        # Mark this minute handled even when another feed is already active;
        # retrying later in the same minute could dispense a second portion.
        return True

    def _process_feeder_events(self):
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
                    True,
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
                    False,
                    reason=reason,
                )
                self.processed.put(
                    command_id,
                    "FAILED",
                    result,
                )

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
        feed_locks = tuple(self.auto_control.feed_lock_codes())
        signature = (
            decision["air"],
            decision["cooler"],
            decision["waterPump"],
            feed_locks,
        )
        if self._status_changed(
            signature,
            "last_control_log_signature",
        ):
            _log(
                "INFO",
                "auto_control_evaluated",
                air=decision["air"],
                cooler=decision["cooler"],
                deviceDryRun=config.DEVICE_DRY_RUN,
                feedLocks=",".join(feed_locks) or "none",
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
            payload = command_result_payload(
                command_id,
                False,
                reason="CONTROLLER_RESTARTED_DURING_COMMAND",
            )
            self.processed.put(
                command_id,
                "FAILED",
                payload,
            )
            if metadata.get("source", "MANUAL") != "SCHEDULE":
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

    def _read_compact_water_levels(self):
        try:
            levels = self.sensor_manager.read_water_levels()
        except Exception:
            levels = {}
        return {
            name: _level_value(levels.get(name))
            for name in topics.WATER_LEVEL_FIELDS
        }

    def _status_changed(self, signature, signature_attribute):
        previous_signature = getattr(self, signature_attribute)
        if signature != previous_signature:
            setattr(self, signature_attribute, signature)
            return True
        return False

    def _publish_telemetry(self, payload):
        # ManagedMQTT already logs real publish failures and reconnects.
        # Normal QoS 1 success is intentionally silent to keep the serial log
        # focused on state changes, commands and actionable faults.
        self._publish_json(
            topics.TELEMETRY,
            payload,
            qos=self.telemetry_qos,
            retain=self.telemetry_retain,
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
        last_ntp_attempt = time.ticks_add(
            time.ticks_ms(),
            -config.NTP_RETRY_INTERVAL_MS,
        )
        last_ntp_success = None
        last_gc = time.ticks_ms()
        last_outbox = time.ticks_ms()
        last_water_level_safety = time.ticks_add(
            time.ticks_ms(),
            -config.WATER_LEVEL_SAFETY_CHECK_INTERVAL_MS,
        )
        last_sensor_recovery = time.ticks_ms()

        while True:
            now = time.ticks_ms()
            self.sensor_manager.tick()
            self.feeder.tick(now)
            self.auto_control.tick(now_ms=now)
            if _due(
                now,
                last_water_level_safety,
                config.WATER_LEVEL_SAFETY_CHECK_INTERVAL_MS,
            ):
                last_water_level_safety = now
                self.auto_control.enforce_water_level_safety(
                    self._read_compact_water_levels(),
                    now_ms=now,
                )
            self._sync_feeder_interlock()

            if _due(
                now,
                last_sensor_recovery,
                config.SENSOR_REINIT_INTERVAL_MS,
            ):
                last_sensor_recovery = now
                recovered = self.sensor_manager.recover_missing()
                if recovered:
                    _log(
                        "INFO",
                        "sensor_recovery_succeeded",
                        sensors=",".join(recovered),
                    )

            network_safe = (
                config.FEEDER_DRY_RUN
                or not self.feeder.busy
            )
            self.mqtt.loop(allow_reconnect=network_safe)

            # Synchronize the UTC RTC before publishing any timestamped
            # telemetry or retained device state. A plausible persisted RTC
            # value is not proof of synchronization during this boot.
            if self.wifi.is_connected() and network_safe:
                ntp_due = (
                    (
                        last_ntp_success is None
                        and _due(
                            now,
                            last_ntp_attempt,
                            config.NTP_RETRY_INTERVAL_MS,
                        )
                    )
                    or (
                        last_ntp_success is not None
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

            if self.just_connected:
                self.just_connected = False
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

            if is_time_synchronized():
                # The feeder flag gates only scheduled daily execution.
                # Manual FEED commands always use the stored amount below.
                self.scheduler.tick(
                    self._run_scheduled_feeding,
                    auto_enabled=(
                        self.auto_control.config.is_enabled("feeder")
                    ),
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
                sensor_errors = tuple(
                    sorted(
                        str(
                            item.get("code")
                            or item.get("message")
                            or "UNKNOWN"
                        )
                        if isinstance(item, dict)
                        else str(item)
                        for item in values.get("errors", [])
                    )
                )
                sensor_signature = (
                    health["ammonia"],
                    health["ina3221"],
                    health["ph"],
                    health["temperature"],
                    health["waterLevel"],
                    sensor_errors,
                )
                if self._status_changed(
                    sensor_signature,
                    "last_sensor_log_signature",
                ):
                    _log(
                        (
                            "WARNING"
                            if values.get("errors")
                            else "INFO"
                        ),
                        "sensor_measurement_completed",
                        ammonia=health["ammonia"],
                        errors=",".join(sensor_errors) or "none",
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


def main():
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


if __name__ == "__main__":
    main()
