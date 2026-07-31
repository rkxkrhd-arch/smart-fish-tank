"""MQTT topics published by the sensing-only firmware."""

import config

ROOT = "smartfishtank/%s" % config.AQUARIUM_ID

TELEMETRY = ROOT + "/telemetry"
DEVICE_COOLER = ROOT + "/device/cooler"
DEVICE_AIR = ROOT + "/device/air"
DEVICE_WATER_PUMP = ROOT + "/device/water-pump"

# Backend -> broker -> Pico
CONTROL_CONFIG = ROOT + "/control/config"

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
