"""MQTT topics published by the sensing-only firmware."""

import config

ROOT = "smartfishtank/%s" % config.AQUARIUM_ID

TELEMETRY = ROOT + "/telemetry"

TELEMETRY_FIELDS = (
    "sequence",
    "measuredAt",
    "temperature",
    "ph",
    "waterLevel",
    "ammonia",
)

WATER_LEVEL_FIELDS = (
    "tankNormal",
    "tankAbnormal",
    "freshwaterAvailable",
)
