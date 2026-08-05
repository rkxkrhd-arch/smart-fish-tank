"""Smart Fish Tank Pico 2 W integrated control boot file."""

import config
from machine import Pin


# Set physical MOSFET inputs inactive before main.py imports and initializes
# sensors or networking. DeviceController repeats this initialization and owns
# the pins for the rest of the runtime.
_BOOT_OUTPUTS = []
for _device, _pin_number in (
    ("waterPump", config.PIN_WATER_PUMP),
    ("air", config.PIN_AIR),
    ("cooler", config.PIN_COOLER),
):
    try:
        _active_high = config.DEVICE_OUTPUT_ACTIVE_HIGH[_device]
        _inactive = 0 if _active_high else 1
        _BOOT_OUTPUTS.append(
            Pin(_pin_number, Pin.OUT, value=_inactive)
        )
    except Exception as _error:
        print(
            "[ERROR] boot_actuator_off_failed device=%s reason=%s"
            % (_device, _error)
        )

print("[INFO] boot_started device=pico2w mode=water-quality-control")
