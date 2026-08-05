"""MQTT topics for sensing, automatic control and feeding."""

import config


ROOT = "smartfishtank/%s" % config.AQUARIUM_ID

# Pico -> broker -> Backend
TELEMETRY = ROOT + "/telemetry"
DEVICE_COOLER = ROOT + "/device/cooler"
DEVICE_AIR = ROOT + "/device/air"
DEVICE_WATER_PUMP = ROOT + "/device/water-pump"
FEEDER_RESULT = ROOT + "/commands/result"

# Backend -> broker -> Pico
CONTROL_CONFIG = ROOT + "/control/config"
FEEDER_COMMAND = ROOT + "/commands/feeder"
FEEDER_SCHEDULE_CONFIG = ROOT + "/config/feeder/schedules"

CONTROL_SUBSCRIPTIONS = (
    (CONTROL_CONFIG, 1),
    (FEEDER_COMMAND, 1),
    (FEEDER_SCHEDULE_CONFIG, 1),
)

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