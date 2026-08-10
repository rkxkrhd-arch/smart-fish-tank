"""Copy this file to secrets.py and replace every placeholder locally.

secrets.py contains device-specific credentials and must never be committed.
"""

WIFI_SSID = "CHANGE_ME"
# Use None or "" for an open Wi-Fi network.
WIFI_PASSWORD = "CHANGE_ME"

MQTT_HOST = "broker.example.com"
MQTT_PORT = 8883
MQTT_USERNAME = "pico"
MQTT_PASSWORD = "CHANGE_ME"

MQTT_USE_TLS = True
MQTT_TLS_VERIFY = True
MQTT_CA_FILE = "/certs/ca.crt"
MQTT_CLIENT_CERT = None
MQTT_CLIENT_KEY = None
