# Smart Fish Tank Pico 2 W 펌웨어

Raspberry Pi Pico 2 W에서 수온·pH·수위·암모니아를 측정하고, 로컬 자동제어와 MQTT 전송 및 급여기 제어를 수행하는 MicroPython 펌웨어다.

## 현재 안전 설정

- 냉각팬 GP3, 에어펌프 GP15, 담수 보충펌프 GP12는 부팅 시 먼저 OFF로 초기화한다.
- 저수위는 `tankNormal=false`, `tankAbnormal=false`일 때 확정한다.
- 보충펌프가 시작된 뒤에는 `tankNormal=true` 또는 `freshwaterAvailable=false`가 확인되면 최대 200ms 안에 OFF된다.
- 보충펌프는 저수위가 확인되면 `tankNormal=true` 또는 `freshwaterAvailable=false`가 될 때까지 계속 작동한다. `tankAbnormal`은 작동 중인 펌프를 끄지 않는다.
- MOSFET 자동제어와 급여기 실출력이 모두 활성화되어 있다. 급여기는 유효한 예약 또는 수동 급여 명령이 있을 때만 움직인다.
- 설치된 PCA9685 개별 주소는 `0x60`이며 `0x70`은 All Call 주소다.

## Pico 업로드 파일

운영에 필요한 파일:

```text
boot.py
main.py
config.py
topics.py
time_utils.py
mqtt_client.py
sensors.py
sensor_math.py
calibration.py
auto_control.py
auto_control_runtime.py
control_config.py
device_controller.py
feeder.py
scheduler.py
storage.py
drivers/
secrets.py
calibration.json
```

`secrets.py`와 `calibration.json`은 장치에만 저장하며 Git에 커밋하지 않는다. `control_config.json`, `feeder_schedules.json`, `processed_commands.json`, `scheduler_state.json`, `critical_outbox.json`은 실행 중 생성되는 파일이다. 부팅 시 자동제어는 저장된 이전 ON/OFF 값과 관계없이 모든 축을 활성화하며, 백엔드의 retained `control/config` 메시지가 도착하면 그 값으로 갱신한다. 물리 출력은 부팅 시 OFF이고 유효한 센서 조건이 확인된 뒤에만 작동한다.

진단할 때만 별도로 업로드하거나 Thonny 편집기에서 실행하는 파일:

```text
ammonia_calibrate.py
ammonia_test.py
ph_calibrate.py
feeder_angle_calibrate.py
feeder_connection_diagnose.py
feeder_test.py
hardware_actuator_test.py
```

## MQTT 계약

센싱 데이터:

```text
Topic: smartfishtank/e205/telemetry
QoS: 1
Retain: true
```

```json
{
  "sequence": 42,
  "measuredAt": "2026-08-04T10:00:00+09:00",
  "temperature": 25.0,
  "ph": 8.2,
  "waterLevel": {
    "tankNormal": true,
    "tankAbnormal": true,
    "freshwaterAvailable": true
  },
  "ammonia": "SAFE"
}
```

NTP 동기화 전에는 `measuredAt`이 `null`이다. pH 보정 전에는 `ph`도 `null`이다.

시리얼 로그는 부팅·네트워크 연결 변화·센서 상태 변화·자동제어 결정 변화·액추에이터 변경·급여 이벤트·오류만 출력한다. 정상 텔레메트리 발행은 5초마다 계속 수행하지만 성공 로그는 반복 출력하지 않는다.

자동제어 설정:

```text
Topic: smartfishtank/e205/control/config
```

```json
{
  "water": true,
  "cooler": true,
  "air": true,
  "feeder": true
}
```

`cooler`는 수온 정책, `air`는 pH와 암모니아 정책, `water`는 수위 정책을 켜고 끈다. `feeder`는 예약 급여만 켜고 끄며 수동 급여는 저장된 급여량을 그대로 사용한다.

단일 일일 급여 설정:

```text
Topic: smartfishtank/e205/config/feeder/schedules
```

```json
{
  "configVersion": 1,
  "schedules": [
    {
      "time": "08:00",
      "targetGrams": 1.0
    }
  ]
}
```

수동 급여:

```text
Topic: smartfishtank/e205/commands/feeder
```

```json
{
  "commandId": "feed-20260804-001",
  "action": "FEED",
  "expiresAt": "2026-08-04T10:05:00+09:00"
}
```

`action`은 생략할 수 없다. `durationMs`와 `targetGrams`는 수동 명령에 넣지 않으며 저장된 스케줄의 양을 사용한다.

급여 결과:

```text
Topic: smartfishtank/e205/commands/result
```

```json
{"commandId":"feed-20260804-001","success":true}
```

실패 시에만 `reason`이 추가된다.

## 보정과 실장 순서

1. pH 6.86과 pH 4.01 표준용액으로 `ph_calibrate.py`를 실행한다.
2. 암모니아 보정값과 실제 카드 위치를 확인한다.
3. 빈 급여통 상태에서 `feeder_connection_diagnose.py`로 서보 움직임을 확인한다.
4. 사료가 준비되면 `feeder_test.py`의 0.5초 토출량을 여러 번 측정해 평균 `gramsPerSecond`를 기록한다.
5. 서보 전원, 공통 GND, OE 연결과 시작각 140도·급여각 130도를 확인한다. 운영 설정은 `FEEDER_DRY_RUN=false`다.
6. 펌프 유량 시험에서 저수위부터 정상 수위까지 연속 보충되고 정상 접점 감지 후 즉시 정지하는지 확인한다.

펌프·팬·급여기 전체를 한 번에 하나씩 짧게 실장 점검하려면 `main.py`를 중지하고 `hardware_actuator_test.py`를 실행한다. 이 파일은 두 DRY RUN 설정을 의도적으로 무시하므로 실제 부하 전원과 물 공급 상태를 먼저 확인해야 한다.

## 호스트 테스트

저장소 루트의 Python으로 다음 테스트를 실행한다.

```text
python -m unittest discover -s tests -v
```

현재 염도 비중 판정 기준은 코드에 있지만 실제 염도 센서 입력과 MQTT 필드는 구현되지 않았다.
