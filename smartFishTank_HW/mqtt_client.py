"""Dependency-free MQTT 3.1.1 client and reconnect manager for MicroPython.

Supports username/password, LWT, QoS 0/1, retained messages, subscriptions,
non-blocking message checks, Wi-Fi recovery, and optional TLS.
"""

import time
import socket
import struct

try:
    import config
except ImportError:
    config = None

try:
    import ujson as json
except ImportError:
    import json


class MQTTProtocolError(Exception):
    pass


class MQTTTimeoutError(OSError):
    def __init__(self, stage, elapsed_ms, cause=None):
        self.stage = str(stage)
        self.elapsed_ms = int(elapsed_ms)
        self.cause = None if cause is None else str(cause)
        message = "MQTT timeout stage=%s elapsedMs=%d" % (
            self.stage,
            self.elapsed_ms,
        )
        if self.cause:
            message += " cause=%s" % self.cause
        super().__init__(message)


def _log(level, event, **fields):
    if (
        level == "DEBUG"
        and not getattr(config, "MQTT_DEBUG_LOGS", False)
    ):
        return
    parts = ["[%s]" % level, event]
    for key in sorted(fields):
        parts.append("%s=%s" % (key, fields[key]))
    print(" ".join(parts))


def _ticks_ms():
    function = getattr(time, "ticks_ms", None)
    if function:
        return function()
    return int(time.monotonic() * 1000)


def _ticks_add(value, delta):
    function = getattr(time, "ticks_add", None)
    if function:
        return function(value, delta)
    return int(value + delta)


def _ticks_diff(newer, older):
    function = getattr(time, "ticks_diff", None)
    if function:
        return function(newer, older)
    return int(newer - older)


def _sleep_ms(milliseconds):
    function = getattr(time, "sleep_ms", None)
    if function:
        function(milliseconds)
    else:
        time.sleep(float(milliseconds) / 1000.0)


def _bytes(value):
    if value is None:
        return None
    if isinstance(value, bytes):
        return value
    return str(value).encode("utf-8")


def _encode_remaining_length(value):
    value = int(value)
    output = bytearray()
    while True:
        digit = value % 128
        value //= 128
        if value:
            digit |= 0x80
        output.append(digit)
        if not value:
            return bytes(output)


def _packet_identifier_bytes(value):
    return struct.pack("!H", int(value) & 0xFFFF)


def _mqtt_string(value):
    value = _bytes(value) or b""
    return struct.pack("!H", len(value)) + value


def _would_block(error):
    code = error.args[0] if getattr(error, "args", None) else None
    # EAGAIN/EWOULDBLOCK/EINPROGRESS only. ETIMEDOUT(110) is a real failure.
    return code in (11, 35, 115)


def _is_timeout(error):
    if isinstance(error, MQTTTimeoutError):
        return True
    code = error.args[0] if getattr(error, "args", None) else None
    if code in (60, 110, 10060):
        return True
    message = str(error).upper()
    return "ETIMEDOUT" in message or "TIMED OUT" in message


def _stage_error(stage, started_ms, error):
    elapsed_ms = max(0, _ticks_diff(_ticks_ms(), started_ms))
    if _is_timeout(error):
        return MQTTTimeoutError(stage, elapsed_ms, error)
    _log(
        "ERROR",
        "mqtt_stage_failed",
        elapsedMs=elapsed_ms,
        reason=error,
        stage=stage,
    )
    return error


def _stage_complete(stage, started_ms, **fields):
    fields["elapsedMs"] = max(0, _ticks_diff(_ticks_ms(), started_ms))
    fields["stage"] = stage
    _log("DEBUG", "mqtt_stage_completed", **fields)


def create_ssl_context(use_tls, verify=True, ca_file=None, cert_file=None, key_file=None):
    if not use_tls:
        return None
    import ssl

    protocol = getattr(ssl, "PROTOCOL_TLS_CLIENT", None)
    if protocol is None:
        protocol = getattr(ssl, "PROTOCOL_TLS", 0)
    context = ssl.SSLContext(protocol)

    if verify:
        try:
            context.check_hostname = True
        except Exception:
            pass
        context.verify_mode = ssl.CERT_REQUIRED
        if ca_file:
            try:
                context.load_verify_locations(cafile=ca_file)
            except TypeError:
                context.load_verify_locations(ca_file)
    else:
        try:
            context.check_hostname = False
        except Exception:
            pass
        context.verify_mode = ssl.CERT_NONE

    if cert_file and key_file:
        try:
            context.load_cert_chain(cert_file, key_file)
        except TypeError:
            context.load_cert_chain(certfile=cert_file, keyfile=key_file)
    return context


class MQTTClient:
    def __init__(
        self,
        client_id,
        server,
        port=1883,
        user=None,
        password=None,
        keepalive=30,
        ssl_context=None,
        server_hostname=None,
        socket_timeout=10,
        ping_timeout=5,
    ):
        self.client_id = _bytes(client_id)
        self.server = server
        self.port = int(port)
        self.user = _bytes(user)
        self.password = _bytes(password)
        self.keepalive = int(keepalive)
        self.ssl_context = ssl_context
        self.server_hostname = server_hostname or server
        self.socket_timeout = int(socket_timeout)
        self.ping_timeout = max(1, int(ping_timeout))
        self.sock = None
        self.callback = None
        self.pid = 0
        self.will_topic = None
        self.will_message = None
        self.will_qos = 0
        self.will_retain = False
        self.ping_sent_ms = None
        self.ping_deadline_ms = None

    def set_callback(self, callback):
        self.callback = callback

    def set_last_will(self, topic, message, retain=False, qos=0):
        if qos not in (0, 1):
            raise ValueError("only QoS 0 and 1 are supported")
        self.will_topic = _bytes(topic)
        self.will_message = _bytes(message)
        self.will_qos = int(qos)
        self.will_retain = bool(retain)

    def _next_pid(self):
        self.pid = (self.pid % 65535) + 1
        return self.pid

    def _set_timeout(self, seconds):
        if self.sock is None:
            return
        try:
            self.sock.settimeout(seconds)
        except Exception:
            pass

    def _set_blocking(self, blocking):
        if self.sock is None:
            return
        try:
            self.sock.setblocking(blocking)
        except Exception:
            self._set_timeout(None if blocking else 0)

    def _read_exact(self, length):
        output = bytearray()
        while len(output) < length:
            chunk = self.sock.read(length - len(output))
            if chunk is None:
                raise OSError("socket closed while reading")
            if len(chunk) == 0:
                raise OSError("socket closed")
            output.extend(chunk)
        return bytes(output)

    def _read_byte(self):
        value = self.sock.read(1)
        if value is None:
            return None
        if len(value) == 0:
            raise OSError("socket closed")
        return value[0]

    def _recv_remaining_length(self):
        multiplier = 1
        value = 0
        for _ in range(4):
            digit = self._read_byte()
            if digit is None:
                raise OSError("socket closed while reading MQTT length")
            value += (digit & 0x7F) * multiplier
            if not digit & 0x80:
                return value
            multiplier *= 128
        raise MQTTProtocolError("invalid remaining length")

    def _write_all(self, payload):
        view = memoryview(payload)
        sent = 0
        while sent < len(payload):
            count = self.sock.write(view[sent:])
            if count is None:
                count = 0
            if count <= 0:
                raise OSError("socket closed while writing")
            sent += count

    def connect(self, clean_session=True):
        started = _ticks_ms()
        try:
            address = socket.getaddrinfo(
                self.server,
                self.port,
                0,
                socket.SOCK_STREAM,
            )[0][-1]
        except Exception as error:
            raise _stage_error("dns", started, error)
        _stage_complete("dns", started, host=self.server)

        started = _ticks_ms()
        sock = None
        try:
            sock = socket.socket()
            sock.settimeout(self.socket_timeout)
            sock.connect(address)
        except Exception as error:
            try:
                if sock is not None:
                    sock.close()
            except Exception:
                pass
            raise _stage_error("tcp_connect", started, error)
        _stage_complete("tcp_connect", started, port=self.port)

        if self.ssl_context is not None:
            started = _ticks_ms()
            try:
                try:
                    sock = self.ssl_context.wrap_socket(
                        sock,
                        server_hostname=self.server_hostname,
                    )
                except TypeError:
                    sock = self.ssl_context.wrap_socket(sock)
            except Exception as error:
                try:
                    sock.close()
                except Exception:
                    pass
                raise _stage_error("tls_handshake", started, error)
            _stage_complete("tls_handshake", started)
        self.sock = sock
        self._set_timeout(self.socket_timeout)

        flags = 0x02 if clean_session else 0x00
        payload = _mqtt_string(self.client_id)

        if self.will_topic is not None:
            flags |= 0x04 | (self.will_qos << 3)
            if self.will_retain:
                flags |= 0x20
            payload += _mqtt_string(self.will_topic)
            payload += _mqtt_string(self.will_message)

        if self.user is not None:
            flags |= 0x80
            payload += _mqtt_string(self.user)
        if self.password is not None:
            flags |= 0x40
            payload += _mqtt_string(self.password)

        variable_header = (
            b"\x00\x04MQTT"
            + bytes((0x04, flags))
            + struct.pack("!H", self.keepalive)
        )
        remaining = variable_header + payload
        packet = b"\x10" + _encode_remaining_length(len(remaining)) + remaining
        started = _ticks_ms()
        try:
            self._write_all(packet)
        except Exception as error:
            self.close()
            raise _stage_error("mqtt_connect_write", started, error)
        _stage_complete("mqtt_connect_write", started)

        started = _ticks_ms()
        try:
            response = self._read_exact(4)
        except Exception as error:
            self.close()
            raise _stage_error("connack_wait", started, error)
        _stage_complete("connack_wait", started)
        if response[0] != 0x20 or response[1] != 0x02:
            self.close()
            raise MQTTProtocolError("invalid CONNACK: %r" % (response,))
        if response[3] != 0:
            self.close()
            raise MQTTProtocolError("broker rejected connection, code=%d" % response[3])
        return bool(response[2] & 0x01)

    def disconnect(self):
        if self.sock is None:
            return
        try:
            self._write_all(b"\xE0\x00")
        except Exception:
            pass
        try:
            self.sock.close()
        except Exception:
            pass
        self.sock = None
        self.ping_sent_ms = None
        self.ping_deadline_ms = None

    def close(self):
        if self.sock is not None:
            try:
                self.sock.close()
            except Exception:
                pass
        self.sock = None
        self.ping_sent_ms = None
        self.ping_deadline_ms = None

    def _wait_for_ack(self, packet_type, packet_id, stage, attempt=1):
        started = _ticks_ms()
        try:
            while True:
                received = self.wait_msg()
                if (
                    isinstance(received, tuple)
                    and received[0] == packet_type
                    and received[1] == packet_id
                ):
                    _stage_complete(
                        stage,
                        started,
                        attempt=attempt,
                        packetId=packet_id,
                    )
                    return received
        except Exception as error:
            raise _stage_error(stage, started, error)

    def ping(self):
        if self.sock is None:
            raise OSError("MQTT socket is not connected")
        if self.ping_sent_ms is not None:
            return False
        self._set_blocking(True)
        self._set_timeout(self.socket_timeout)
        started = _ticks_ms()
        try:
            self._write_all(b"\xC0\x00")
        except Exception as error:
            raise _stage_error("ping_write", started, error)
        _stage_complete("ping_write", started)
        self.ping_sent_ms = _ticks_ms()
        self.ping_deadline_ms = _ticks_add(
            self.ping_sent_ms,
            self.ping_timeout * 1000,
        )
        return True

    def ping_timed_out(self, now_ms=None):
        if self.ping_deadline_ms is None:
            return False
        if now_ms is None:
            now_ms = _ticks_ms()
        return _ticks_diff(now_ms, self.ping_deadline_ms) >= 0

    def publish(
        self,
        topic,
        message,
        retain=False,
        qos=0,
        qos1_retry_limit=1,
    ):
        if qos not in (0, 1):
            raise ValueError("only QoS 0 and 1 are supported")
        if self.sock is None:
            raise OSError("MQTT socket is not connected")

        topic = _bytes(topic)
        message = _bytes(message) or b""
        variable = _mqtt_string(topic)
        packet_id = None
        if qos == 1:
            packet_id = self._next_pid()
            variable += _packet_identifier_bytes(packet_id)

        base_command = 0x30 | (qos << 1) | (1 if retain else 0)
        remaining = variable + message
        encoded_length = _encode_remaining_length(len(remaining))
        attempts = 1 + (
            max(0, int(qos1_retry_limit)) if qos == 1 else 0
        )
        for attempt in range(1, attempts + 1):
            # MQTT requires DUP=1 when retransmitting the same packet ID.
            command = base_command | (0x08 if attempt > 1 else 0)
            packet = bytes((command,)) + encoded_length + remaining
            self._set_blocking(True)
            self._set_timeout(self.socket_timeout)
            started = _ticks_ms()
            try:
                self._write_all(packet)
            except Exception as error:
                raise _stage_error("publish_write", started, error)
            _stage_complete(
                "publish_write",
                started,
                attempt=attempt,
                packetId=packet_id,
            )

            if qos == 0:
                return
            try:
                self._wait_for_ack(
                    0x40,
                    packet_id,
                    "puback_wait",
                    attempt=attempt,
                )
                return
            except MQTTTimeoutError:
                if attempt >= attempts:
                    raise
                _log(
                    "WARNING",
                    "mqtt_qos1_retry",
                    attempt=attempt + 1,
                    packetId=packet_id,
                )

    def subscribe(self, topic, qos=1):
        if qos not in (0, 1):
            raise ValueError("only QoS 0 and 1 are supported")
        if self.sock is None:
            raise OSError("MQTT socket is not connected")

        packet_id = self._next_pid()
        body = _packet_identifier_bytes(packet_id) + _mqtt_string(topic) + bytes((qos,))
        packet = b"\x82" + _encode_remaining_length(len(body)) + body
        self._set_blocking(True)
        self._set_timeout(self.socket_timeout)
        started = _ticks_ms()
        try:
            self._write_all(packet)
        except Exception as error:
            raise _stage_error("subscribe_write", started, error)
        _stage_complete(
            "subscribe_write",
            started,
            packetId=packet_id,
        )

        received = self._wait_for_ack(
            0x90,
            packet_id,
            "suback_wait",
        )
        if received[2] == 0x80:
            raise MQTTProtocolError("broker rejected subscription")
        return received[2]

    def wait_msg(self, operation=None):
        if self.sock is None:
            raise OSError("MQTT socket is not connected")
        if operation is None:
            operation = self._read_byte()
        if operation is None:
            return None
        remaining_length = self._recv_remaining_length()

        packet_type = operation & 0xF0
        if packet_type == 0xD0:  # PINGRESP
            if remaining_length:
                self._read_exact(remaining_length)
            if self.ping_sent_ms is not None:
                _stage_complete("pingresp_wait", self.ping_sent_ms)
            self.ping_sent_ms = None
            self.ping_deadline_ms = None
            return 0xD0

        if packet_type == 0x40:  # PUBACK
            body = self._read_exact(remaining_length)
            if len(body) != 2:
                raise MQTTProtocolError("invalid PUBACK")
            return (0x40, (body[0] << 8) | body[1])

        if packet_type == 0x90:  # SUBACK
            body = self._read_exact(remaining_length)
            if len(body) < 3:
                raise MQTTProtocolError("invalid SUBACK")
            return (0x90, (body[0] << 8) | body[1], body[2])

        if packet_type == 0x30:  # PUBLISH
            body = self._read_exact(remaining_length)
            if len(body) < 2:
                raise MQTTProtocolError("invalid PUBLISH")
            topic_length = (body[0] << 8) | body[1]
            cursor = 2
            if topic_length <= 0 or len(body) < cursor + topic_length:
                raise MQTTProtocolError("invalid PUBLISH topic length")
            topic = body[cursor : cursor + topic_length]
            cursor += topic_length
            qos = (operation >> 1) & 0x03
            packet_id = None
            if qos:
                if len(body) < cursor + 2:
                    raise MQTTProtocolError("missing PUBLISH packet identifier")
                packet_id = (body[cursor] << 8) | body[cursor + 1]
                cursor += 2
            message = body[cursor:]
            if self.callback is not None:
                retained = bool(operation & 0x01)
                duplicate = bool(operation & 0x08)
                self.callback(topic, message, retained, qos, duplicate)
            if qos == 1:
                self._write_all(b"\x40\x02" + _packet_identifier_bytes(packet_id))
            elif qos > 1:
                raise MQTTProtocolError("QoS 2 is not supported")
            return 0x30

        if remaining_length:
            self._read_exact(remaining_length)
        return packet_type

    def check_msg(self):
        if self.sock is None:
            return None
        self._set_blocking(False)
        try:
            operation = self._read_byte()
        except OSError as error:
            if _would_block(error):
                return None
            raise
        finally:
            # Once the first byte is available, receive the rest of the MQTT
            # packet in blocking mode. This avoids treating a fragmented packet
            # as a closed connection.
            self._set_blocking(True)
            self._set_timeout(self.socket_timeout)
        if operation is None:
            return None
        return self.wait_msg(operation)


class WiFiManager:
    def __init__(self, ssid, password, hostname=None, feed_watchdog=None):
        import network

        self.network = network
        self.ssid = ssid
        self.password = password
        self.hostname = hostname
        self.feed_watchdog = feed_watchdog or (lambda: None)
        interface = getattr(getattr(network, "WLAN", object), "IF_STA", None)
        if interface is None:
            interface = getattr(network, "STA_IF", 0)
        self.wlan = network.WLAN(interface)

    def is_connected(self):
        try:
            return bool(self.wlan.isconnected())
        except Exception:
            return False

    def connect(self, timeout_ms=20_000):
        if self.is_connected():
            return True
        if self.hostname:
            try:
                self.network.hostname(self.hostname)
            except Exception:
                try:
                    self.wlan.config(hostname=self.hostname)
                except Exception:
                    pass
        self.wlan.active(True)
        if self.password in (None, "", b""):
            self.wlan.connect(self.ssid)
        else:
            self.wlan.connect(self.ssid, self.password)
        started = _ticks_ms()
        while not self.is_connected():
            self.feed_watchdog()
            if _ticks_diff(_ticks_ms(), started) >= timeout_ms:
                self.disconnect()
                raise OSError("Wi-Fi connection timed out")
            _sleep_ms(200)
        _log("INFO", "wifi_connected", ip=self.ip_address())
        return True

    def disconnect(self):
        try:
            self.wlan.disconnect()
        except Exception:
            pass

    def ip_address(self):
        try:
            return self.wlan.ifconfig()[0]
        except Exception:
            return None

    def rssi(self):
        try:
            return self.wlan.status("rssi")
        except Exception:
            return None


class ManagedMQTT:
    def __init__(
        self,
        wifi,
        server,
        port,
        client_id,
        username,
        password,
        keepalive=30,
        socket_timeout=10,
        use_tls=False,
        tls_verify=True,
        ca_file=None,
        client_cert=None,
        client_key=None,
        will_topic=None,
        will_payload=None,
        reconnect_min_ms=1000,
        reconnect_max_ms=30000,
        wifi_connect_timeout_ms=20000,
        ping_timeout=5,
        qos1_retry_limit=1,
        feed_watchdog=None,
    ):
        self.wifi = wifi
        self.server = server
        self.port = int(port)
        self.client_id = client_id
        self.username = username
        self.password = password
        self.keepalive = int(keepalive)
        self.socket_timeout = int(socket_timeout)
        self.ping_timeout = max(1, int(ping_timeout))
        self.qos1_retry_limit = max(0, int(qos1_retry_limit))
        self.ssl_context = create_ssl_context(
            use_tls, tls_verify, ca_file, client_cert, client_key
        )
        self.tls_verify = bool(tls_verify)
        self.will_topic = will_topic
        self.will_payload = will_payload
        self.reconnect_min_ms = max(1, int(reconnect_min_ms))
        self.reconnect_max_ms = max(
            self.reconnect_min_ms,
            int(reconnect_max_ms),
        )
        self.wifi_connect_timeout_ms = max(
            1,
            int(wifi_connect_timeout_ms),
        )
        self.feed_watchdog = feed_watchdog or (lambda: None)
        self.callback = None
        self.connected_callback = None
        self.client = None
        self.connected = False
        self.ready = False
        self.subscriptions = []
        self.pending_subscriptions = []
        self.retry_delay_ms = self.reconnect_min_ms
        self.next_retry_ms = _ticks_ms()
        self.last_disconnect_reason = None
        self.connection_failures = 0
        self.publish_failures = 0
        self.last_publish_error = None
        self.last_io_ms = _ticks_ms()

    def set_callback(self, callback):
        self.callback = callback
        if self.client is not None:
            self.client.set_callback(callback)

    def set_connected_callback(self, callback):
        self.connected_callback = callback

    def add_subscription(self, topic, qos=1):
        item = (topic, int(qos))
        if item not in self.subscriptions:
            self.subscriptions.append(item)
            if self.connected and item not in self.pending_subscriptions:
                self.pending_subscriptions.append(item)
                self.ready = False

    def _mark_disconnected(self, reason=None):
        if self.client is not None:
            self.client.close()
        self.client = None
        self.connected = False
        self.ready = False
        self.pending_subscriptions = []
        self.last_disconnect_reason = (
            None if reason is None else str(reason)
        )
        self.next_retry_ms = _ticks_add(
            _ticks_ms(),
            self.retry_delay_ms,
        )
        self.retry_delay_ms = min(
            self.retry_delay_ms * 2,
            self.reconnect_max_ms,
        )
        self.connection_failures += 1
        category = "timeout" if _is_timeout(reason) else "connection"
        stage = getattr(reason, "stage", None)
        elapsed_ms = getattr(reason, "elapsed_ms", None)
        _log(
            "WARNING",
            "mqtt_reconnect_scheduled",
            category=category,
            elapsedMs=elapsed_ms,
            failureCount=self.connection_failures,
            reason=self.last_disconnect_reason,
            retryDelayMs=_ticks_diff(
                self.next_retry_ms,
                _ticks_ms(),
            ),
            stage=stage,
        )

    def _finish_connect(self):
        if self.ready:
            return
        self.ready = True
        _log(
            "INFO",
            "mqtt_ready",
            port=self.port,
            subscriptions=len(self.subscriptions),
        )
        if self.connected_callback:
            self.connected_callback()
        if not self.connected or self.client is None:
            raise OSError("MQTT connection lost during post-connect publish")

    def _subscribe_next(self):
        if not self.pending_subscriptions:
            self._finish_connect()
            return False
        topic, qos = self.pending_subscriptions[0]
        self.feed_watchdog()
        self.client.subscribe(topic, qos)
        self.pending_subscriptions.pop(0)
        self.last_io_ms = _ticks_ms()
        _log(
            "DEBUG",
            "mqtt_subscription_restored",
            remaining=len(self.pending_subscriptions),
            topic=topic,
        )
        if not self.pending_subscriptions:
            self._finish_connect()
        return True

    def connect(self):
        self.feed_watchdog()
        if not self.wifi.is_connected():
            self.wifi.connect(self.wifi_connect_timeout_ms)
        self.feed_watchdog()

        client = MQTTClient(
            client_id=self.client_id,
            server=self.server,
            port=self.port,
            user=self.username,
            password=self.password,
            keepalive=self.keepalive,
            ssl_context=self.ssl_context,
            socket_timeout=self.socket_timeout,
            ping_timeout=self.ping_timeout,
            server_hostname=self.server if self.tls_verify else None,
        )
        client.set_callback(self.callback)
        if self.will_topic and self.will_payload is not None:
            payload = self.will_payload
            if not isinstance(payload, (str, bytes)):
                payload = json.dumps(payload)
            client.set_last_will(self.will_topic, payload, retain=True, qos=1)

        try:
            client.connect(clean_session=True)
        except Exception:
            client.close()
            raise

        self.client = client
        self.connected = True
        self.ready = False
        self.pending_subscriptions = list(self.subscriptions)
        self.retry_delay_ms = self.reconnect_min_ms
        self.next_retry_ms = _ticks_ms()
        self.last_disconnect_reason = None
        self.connection_failures = 0
        self.last_io_ms = _ticks_ms()
        _log(
            "INFO",
            "mqtt_connected",
            pendingSubscriptions=len(self.pending_subscriptions),
            port=self.port,
        )
        if not self.pending_subscriptions:
            self._finish_connect()
        return True

    def loop(self, allow_reconnect=True):
        now = _ticks_ms()
        if not self.wifi.is_connected() and (self.connected or self.client is not None):
            self._mark_disconnected("Wi-Fi offline")

        if not self.connected or self.client is None:
            if (
                allow_reconnect
                and _ticks_diff(now, self.next_retry_ms) >= 0
            ):
                try:
                    self.connect()
                except Exception as error:
                    self._mark_disconnected(error)
            return

        try:
            if self.pending_subscriptions or not self.ready:
                self._subscribe_next()
                return

            if self.client.ping_timed_out(now):
                elapsed_ms = _ticks_diff(
                    now,
                    self.client.ping_sent_ms,
                )
                raise MQTTTimeoutError("pingresp_wait", elapsed_ms)

            operation = self.client.check_msg()
            if operation is not None:
                self.last_io_ms = now
            if self.client.ping_timed_out(now):
                elapsed_ms = _ticks_diff(
                    now,
                    self.client.ping_sent_ms,
                )
                raise MQTTTimeoutError("pingresp_wait", elapsed_ms)
            if (
                self.client.ping_sent_ms is None
                and _ticks_diff(now, self.last_io_ms)
                >= self.keepalive * 500
            ):
                if self.client.ping():
                    self.last_io_ms = now
        except Exception as error:
            self._mark_disconnected(error)

    def publish(self, topic, message, retain=False, qos=0):
        if not self.connected or not self.ready or self.client is None:
            return False
        try:
            self.feed_watchdog()
            self.client.publish(
                topic,
                message,
                retain=retain,
                qos=qos,
                qos1_retry_limit=self.qos1_retry_limit,
            )
            self.last_io_ms = _ticks_ms()
            self.publish_failures = 0
            self.last_publish_error = None
            return True
        except Exception as error:
            self.publish_failures += 1
            self.last_publish_error = str(error)
            _log(
                "ERROR",
                "mqtt_publish_failed",
                failureCount=self.publish_failures,
                qos=qos,
                reason=self.last_publish_error,
                retain=bool(retain),
                topic=topic,
            )
            self._mark_disconnected(error)
            return False

    def publish_json(self, topic, value, retain=False, qos=0):
        return self.publish(
            topic,
            json.dumps(value).encode("utf-8"),
            retain=retain,
            qos=qos,
        )

    def force_reconnect(self):
        self._mark_disconnected("forced reconnect")
        self.retry_delay_ms = self.reconnect_min_ms
        self.next_retry_ms = _ticks_ms()


def default_client_id(prefix="pico"):
    """Return a unique MQTT 3.1.1 client ID no longer than 23 characters."""
    try:
        import machine
        import ubinascii
        suffix = ubinascii.hexlify(machine.unique_id()).decode()[-12:]
    except Exception:
        ticks_ms = getattr(time, "ticks_ms", None)
        fallback = ticks_ms() if ticks_ms else int(time.time() * 1000)
        suffix = str(fallback)[-12:]
    prefix = str(prefix).replace(" ", "-")
    max_prefix = max(1, 23 - 1 - len(suffix))
    return "%s-%s" % (prefix[:max_prefix], suffix)
