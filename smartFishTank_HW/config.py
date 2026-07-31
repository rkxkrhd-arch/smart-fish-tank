"""Smart Fish Tank Pico 2 W sensing and local auto-control configuration.

Hardware used by this firmware:
- Sensor bus I2C0: GP4/GP5
- DS18B20 data: GP2
- Water-level inputs: GP8/GP9/GP10
- Drain water pump MOSFET: GP12
- Cooling fan MOSFET: GP14
- Air pump MOSFET: GP15
"""

PROJECT_VERSION = "4.0.0-sensing-only"
SCHEMA_VERSION = "4.0"
AQUARIUM_ID = "e205"
DEVICE_ID = "raspi-e205-01"
TIMEZONE_NAME = "Asia/Seoul"
TIMEZONE_OFFSET_SECONDS = 9 * 60 * 60

# ---------------------------------------------------------------------------
# GPIO map
# ---------------------------------------------------------------------------
PIN_DS18B20 = 2                 # GP2, physical pin 4
PIN_I2C0_SDA = 4                # GP4, physical pin 6
PIN_I2C0_SCL = 5                # GP5, physical pin 7
PIN_LEVEL_TANK_NORMAL = 8       # GP8, physical pin 11
PIN_LEVEL_TANK_ABNORMAL = 9     # GP9, physical pin 12
PIN_LEVEL_FRESHWATER = 10       # GP10, physical pin 14

# Actuator signal pins. External device power never comes from Pico.
PIN_WATER_PUMP = 12             # GP12, drain/overfill water pump
PIN_COOLER = 14                 # GP14, cooling-fan MOSFET input
PIN_AIR = 15                    # GP15, air-pump MOSFET input

# Keep True until common GND, MOSFET polarity and each load have been checked.
DEVICE_DRY_RUN = True
DEVICE_OUTPUT_ACTIVE_HIGH = {
    "cooler": True,
    "air": True,
    "waterPump": True,
}
WATER_PUMP_MAX_RUN_MS = 10_000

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

MIN_VALID_TEMPERATURE_C = 5.0
MAX_VALID_TEMPERATURE_C = 40.0
PH_SAMPLE_COUNT = 7
PH_MIN_VALID_OUTPUT_V = 0.05
PH_MAX_VALID_OUTPUT_V = 3.05

# ---------------------------------------------------------------------------
# Main loop and telemetry
# ---------------------------------------------------------------------------
TELEMETRY_INTERVAL_MS = 5_000
TELEMETRY_QOS = 1
TELEMETRY_RETAIN = True
DEBUG_PRINT_TELEMETRY = False
MAIN_LOOP_SLEEP_MS = 20
GC_INTERVAL_MS = 30_000

# ---------------------------------------------------------------------------
# MQTT
# ---------------------------------------------------------------------------
MQTT_KEEPALIVE_SECONDS = 30
MQTT_RECONNECT_MIN_MS = 1_000
MQTT_RECONNECT_MAX_MS = 30_000
MQTT_SOCKET_TIMEOUT_SECONDS = 10
MQTT_PING_TIMEOUT_SECONDS = 5
MQTT_QOS1_RETRY_LIMIT = 1
MQTT_STATE_PUBLISHES_PER_LOOP = 1
WIFI_CONNECT_TIMEOUT_MS = 20_000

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
