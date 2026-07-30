"""MQTT topics published by the sensing-only firmware."""

import config

ROOT = "smartfishtank/%s" % config.AQUARIUM_ID

TELEMETRY = ROOT + "/telemetry"
