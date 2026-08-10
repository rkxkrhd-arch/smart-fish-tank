"""Host-side checks for open and password-protected Wi-Fi."""

import sys
import types
import unittest
from unittest.mock import patch

from mqtt_client import WiFiManager


class FakeWLAN:
    IF_STA = 0

    def __init__(self, interface):
        self.interface = interface
        self.connected = False
        self.connect_calls = []
        self.active_calls = []

    def active(self, enabled):
        self.active_calls.append(bool(enabled))

    def connect(self, *args):
        self.connect_calls.append(args)
        self.connected = True

    def disconnect(self):
        self.connected = False

    def isconnected(self):
        return self.connected

    def ifconfig(self):
        return ("192.0.2.10", "255.255.255.0", "192.0.2.1", "192.0.2.1")


class WiFiManagerTest(unittest.TestCase):
    def make_manager(self, password):
        network = types.ModuleType("network")
        network.WLAN = FakeWLAN
        network.hostname = lambda _value: None
        with patch.dict(sys.modules, {"network": network}):
            return WiFiManager("test-ssid", password)

    def test_open_wifi_omits_password_argument(self):
        for password in (None, "", b""):
            with self.subTest(password=password):
                manager = self.make_manager(password)
                self.assertTrue(manager.connect())
                self.assertEqual(
                    manager.wlan.connect_calls,
                    [("test-ssid",)],
                )

    def test_protected_wifi_passes_password_argument(self):
        manager = self.make_manager("secret-password")
        self.assertTrue(manager.connect())
        self.assertEqual(
            manager.wlan.connect_calls,
            [("test-ssid", "secret-password")],
        )


if __name__ == "__main__":
    unittest.main()
