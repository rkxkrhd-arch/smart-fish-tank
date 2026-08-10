PROJECT_VERSION = "6.2.0-safety-hardening"
SCHEMA_VERSION = "4.0"
AQUARIUM_ID = "e205"
DEVICE_ID = "raspi-e205-01"
TIMEZONE_NAME = "Asia/Seoul"
TIMEZONE_OFFSET_SECONDS = 9 * 60 * 60

PIN_DS18B20 = 2                 # GP2, physical pin 4
PIN_I2C0_SDA = 4                # GP4, physical pin 6
PIN_I2C0_SCL = 5                # GP5, physical pin 7
PIN_I2C1_SDA = 6                # GP6, physical pin 9
PIN_I2C1_SCL = 7                # GP7, physical pin 10
PIN_LEVEL_TANK_NORMAL = 8       # GP8, physical pin 11
PIN_LEVEL_TANK_ABNORMAL = 9     # GP9, physical pin 12
PIN_LEVEL_FRESHWATER = 10       # GP10, physical pin 14

PIN_WATER_PUMP = 12             # GP12, low-level freshwater refill pump
PIN_COOLER = 3                  # GP3, cooling-fan MOSFET input
PIN_AIR = 15                    # GP15, air-pump MOSFET input

DEVICE_DRY_RUN = False
DEVICE_ENABLED = {
    "cooler": True,
    "air": True,
    "waterPump": True,
}
DEVICE_OUTPUT_ACTIVE_HIGH = {
    "cooler": True,
    "air": True,
    "waterPump": True,
}

# Start refilling after both tank-level contacts remain false for the required
# confirmation count. Once started, tankNormal=true or
# freshwaterAvailable=false ends the refill; tankAbnormal does not.
WATER_PUMP_MAX_RUN_MS = None
WATER_LEVEL_SAFETY_CHECK_INTERVAL_MS = 200

PH_DISPLAY_MIN = 7.6
PH_DISPLAY_MAX = 8.6
PH_DANGER_LOW_BELOW = 7.8
PH_NORMAL_MIN = 8.1
PH_NORMAL_MAX = 8.3
PH_DANGER_HIGH_AT = 8.5

TEMPERATURE_DISPLAY_MIN_C = 22.0
TEMPERATURE_DISPLAY_MAX_C = 30.0
TEMPERATURE_NORMAL_MIN_C = 24.0
TEMPERATURE_WARNING_HIGH_C = 27.0
TEMPERATURE_DANGER_HIGH_C = 28.0

SALINITY_DISPLAY_MIN_SG = 1.018
SALINITY_DISPLAY_MAX_SG = 1.030
SALINITY_WARNING_LOW_SG = 1.021
SALINITY_NORMAL_MIN_SG = 1.024
SALINITY_NORMAL_MAX_SG = 1.026
SALINITY_DANGER_HIGH_SG = 1.028

CONTROL_CONFIRM_SAMPLES = 3
CONTROL_SENSOR_STALE_MS = 20_000
SENSOR_REINIT_INTERVAL_MS = 60_000
TEMPERATURE_COOLER_ON_C = 27.0
TEMPERATURE_COOLER_OFF_C = 26.5
PH_AIR_ON_BELOW = 8.1
PH_AIR_OFF_AT_OR_ABOVE = 8.1
AMMONIA_SAFE_RELEASE_MS = 30 * 60 * 1000
WATER_LEVEL_CONFIRM_SAMPLES = 2

# Existing feeder interlocks remain unchanged by the water-quality update.
TEMPERATURE_FEED_LOCK_C = 27.0
TEMPERATURE_FEED_LOCK_AFTER_MS = 30 * 60 * 1000
TEMPERATURE_FEED_UNLOCK_BELOW_C = 26.0
TEMPERATURE_FEED_UNLOCK_AFTER_MS = 15 * 1000
PH_FEED_LOCK_AFTER_MS = 30 * 60 * 1000
PH_FEED_UNLOCK_AFTER_MS = 15 * 1000

LEVEL_ACTIVE_LOW = {
    "tankNormal": True,
    "tankAbnormal": True,
    "freshwaterAvailable": True,
}
LEVEL_DEBOUNCE_MS = 100

# ---------------------------------------------------------------------------
# Sensor I2C0
# ---------------------------------------------------------------------------
I2C0_FREQUENCY = 100_000
ADS1115_ADDRESS = 0x48
# The user's current INA3221 was detected at 0x41. It is not published in the
# compact telemetry path, but the address is retained for correct discovery.
INA3221_ADDRESS = 0x41
TCS34725_ADDRESS = 0x29

ADS1115_GAIN_VOLTS = 4.096
ADS1115_DATA_RATE = 128
ADS1115_PH_CHANNEL = 0
INA_SHUNT_OHMS = (0.1, 0.1, 0.1)
# False means the board is optional connection-diagnostics hardware. A missing
# INA3221 is then reported as SKIPPED instead of inflating sensor errorCount.
INA_MEASUREMENT_CONFIGURED = False

TCS34725_INTEGRATION_MS = 50.4
TCS34725_GAIN = 4
TCS34725_MIN_CLEAR = 50
AMMONIA_SAMPLE_COUNT = 7
AMMONIA_SAMPLE_DELAY_MS = 60
AMMONIA_CONFIRM_SAMPLES = 3
AMMONIA_CALIBRATION_SAMPLE_COUNT = 30
AMMONIA_CALIBRATION_DISCARD_COUNT = 5
AMMONIA_CALIBRATION_SAMPLE_DELAY_MS = 60
AMMONIA_CALIBRATION_MAX_RATIO_SPREAD = 0.015
AMMONIA_CALIBRATION_MAX_CLEAR_SPREAD_RATIO = 0.20
AMMONIA_CALIBRATION_MIN_PROFILE_DISTANCE = 0.020

MIN_VALID_TEMPERATURE_C = 5.0
MAX_VALID_TEMPERATURE_C = 40.0
PH_SAMPLE_COUNT = 7
PH_CALIBRATION_SAMPLE_COUNT = 30
PH_CALIBRATION_DISCARD_COUNT = 5
PH_CALIBRATION_SAMPLE_DELAY_MS = 100
PH_CALIBRATION_MAX_SPREAD_MV = 30.0
PH_CALIBRATION_NEUTRAL_PH = 6.86
PH_CALIBRATION_ACID_PH = 4.01
PH_MIN_VALID_OUTPUT_V = 0.05
PH_MAX_VALID_OUTPUT_V = 3.05

# ---------------------------------------------------------------------------
# PCA9685 + SG90 feeder
# ---------------------------------------------------------------------------
I2C1_FREQUENCY = 100_000
# The installed board was detected at its individual address 0x60. Address
# 0x70 is the PCA9685 All Call address and must not be used as the device ID.
PCA9685_ADDRESS = 0x60
PCA9685_FREQUENCY_HZ = 50
FEEDER_ENABLED = True
# Physical main.py integration is enabled after external 5V, common GND,
# OE-GND, address 0x60 and the calibrated angles were confirmed.
FEEDER_DRY_RUN = False
FEEDER_CHANNEL = 0
FEEDER_IDLE_ANGLE = 140
FEEDER_ACTIVE_ANGLE = 130
FEEDER_MIN_US = 600
FEEDER_MAX_US = 2400
FEEDER_RETURN_SETTLE_MS = 350
FEEDER_MIN_DURATION_MS = 100
FEEDER_MAX_DURATION_MS = 10_000
# Pellet-count calibration runs the gate for a short, repeatable interval.
# The measured pellets-per-second value is device-specific and is saved only
# after feeder_calibrate.py completes; there is no uncalibrated fallback rate.
FEEDER_CALIBRATION_RUN_DURATION_MS = 200
FEEDER_CALIBRATION_RUN_COUNT = 10
FEEDER_CALIBRATION_BETWEEN_RUNS_MS = 650

# ---------------------------------------------------------------------------
# Main loop and telemetry
# ---------------------------------------------------------------------------
TELEMETRY_INTERVAL_MS = 5_000
TELEMETRY_QOS = 1
TELEMETRY_RETAIN = True
# Physical integration diagnostics: print the exact compact sensor payload
# sent to MQTT once per telemetry cycle. Keep this to one line so actuator and
# network state-change logs remain readable alongside the measured values.
DEBUG_PRINT_TELEMETRY = True
# Compatibility for a Pico that temporarily runs an older main.py during a
# staged upload. The current main.py logs only state changes and does not use
# this value, but retaining it prevents a mixed-version boot from crashing.
STATUS_LOG_INTERVAL_MS = 300_000
MAIN_LOOP_SLEEP_MS = 20
GC_INTERVAL_MS = 30_000

# ---------------------------------------------------------------------------
# MQTT
# ---------------------------------------------------------------------------
MQTT_KEEPALIVE_SECONDS = 30
MQTT_RECONNECT_MIN_MS = 1_000
MQTT_RECONNECT_MAX_MS = 30_000
# MQTT runs in the same MicroPython thread as local control. Keep each network
# wait bounded so a missing PUBACK cannot delay a water-level safety stop for
# tens of seconds. QoS 1 delivery is retried after reconnect by the next
# telemetry cycle; critical command results are additionally persisted.
MQTT_SOCKET_TIMEOUT_SECONDS = 3
MQTT_PING_TIMEOUT_SECONDS = 3
MQTT_QOS1_RETRY_LIMIT = 0
MQTT_STATE_PUBLISHES_PER_LOOP = 1
MQTT_DEBUG_LOGS = False
WIFI_CONNECT_TIMEOUT_MS = 20_000
MQTT_INCOMING_QUEUE_LIMIT = 16

# ---------------------------------------------------------------------------
# Time synchronization
# ---------------------------------------------------------------------------
NTP_HOST = "pool.ntp.org"
NTP_RETRY_INTERVAL_MS = 60_000
NTP_RESYNC_INTERVAL_MS = 6 * 60 * 60 * 1000

# ---------------------------------------------------------------------------
# Local calibration
# ---------------------------------------------------------------------------
CALIBRATION_FILE = "/calibration.json"
CONTROL_CONFIG_FILE = "/control_config.json"
# Start every automatic-control policy enabled until the retained backend
# configuration arrives. The persisted file remains a diagnostic record but
# must not preserve an old OFF state across a device reboot.
CONTROL_CONFIG_LOAD_SAVED_ON_BOOT = True
SCHEDULE_FILE = "/feeder_schedules.json"
SCHEDULER_STATE_FILE = "/scheduler_state.json"
PROCESSED_COMMANDS_FILE = "/processed_commands.json"
CRITICAL_OUTBOX_FILE = "/critical_outbox.json"
PROCESSED_COMMAND_LIMIT = 60
CRITICAL_OUTBOX_LIMIT = 50
