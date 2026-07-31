# Smart Fish Tank Hardware Firmware

Raspberry Pi Pico 2 W에서 수질 센서를 읽고, 측정값을 MQTT로 전송하며, 급여기와 로컬 자동제어 기능을 단계적으로 통합하는 Smart Fish Tank 하드웨어 펌웨어 프로젝트입니다.

---

## 1. 프로젝트 목표

현재 펌웨어의 목표는 다음과 같습니다.

- DS18B20 수온 측정
- SEN0161-V2와 ADS1115를 이용한 pH 측정
- TCS34725와 Seachem Ammonia Alert를 이용한 암모니아 색상 판정
- INA3221 연결 상태 확인
- 수위 센서 3개 입력
- 센싱 데이터 MQTT 전송
- Wi-Fi·MQTT 연결 복구
- PCA9685와 SG90을 이용한 자동·수동 급여
- 센서 상태 기반 로컬 자동제어
- 냉각팬·에어펌프·배수펌프 안전 제어
- 명령·예약·중요 결과의 로컬 저장과 재부팅 복구

---

## 2. 현재 결과 요약

### 2.1 `develop`에 병합 완료된 기능

| JIRA | 작업 | 결과 |
|---|---|---|
| `S15P11E205-130` | Pico 핀 설정 | 센서 핀맵과 배선 문서 정리 |
| `S15P11E205-149` | 센서 드라이버 | DS18B20, 수위 입력, ADS1115, INA3221, TCS34725 통합 |
| `S15P11E205-150` | 센싱 전용 펌웨어 정리 | 급여기·액추에이터 코드를 제거하고 센싱 중심 구조로 정리 |
| `S15P11E205-151` | 센서 오류 처리 | 센서별 오류 격리와 잘못된 측정값 `null` 처리 |
| `S15P11E205-152` | 저장소 작업 규칙 | JIRA·GitLab 규칙과 비밀정보·상태 파일 제외 규칙 작성 |
| `S15P11E205-153` | pH 센서 보정 | pH 4.00·7.00 기준 2점 보정과 로컬 저장 |
| `S15P11E205-154` | 암모니아 색상 판정 | 4단계 기준색 등록과 연속 측정 기반 판정 |
| `S15P11E205-155` | MQTT 센싱 데이터 전송 | 5초 주기, QoS 1, Retain 전송 |
| `S15P11E205-156` | MQTT Payload 최소화 | 필수 센싱 필드만 남긴 compact payload 적용 |
| `S15P11E205-157` | MQTT 재연결 | Wi-Fi·MQTT 재연결과 전송 실패 로그 처리 |


### 2.2 급여 기능 브랜치 결과

포함된 작업:

- PCA9685 PWM·SG90 각도 구동
- 부팅 시 서보 채널 OFF
- 수동 MQTT 급여 명령
- 로컬 예약 급여
- 수동·예약 급여의 공통 실행 경로
- 중복·만료·retained·busy 명령 거부
- 급여 결과·상태 발행
- 처리 명령, 예약, 중요 결과 outbox 저장
- 재부팅 중 중단된 급여 명령 복구
- 수동 실장 시험용 `feeder_test.py`

### 2.3 현재 작업 트리의 추가 구현

상태 의미:

- **코드 완료**: 정적 코드 기준으로 요구 흐름이 구현됨
- **부분 완료**: 주요 코드는 있으나 완료 조건 일부가 남음
- **실장 검증 필요**: Pico·센서·액추에이터 또는 브로커에서 실제 확인 필요

| JIRA Task | 작업 | 현재 상태 | 남은 확인 |
|---|---|---|---|
| `201` | PCA9685·SG90 급여기 구동 | 코드 완료 | 실제 I2C 주소와 서보 각도·급여량 검증 |
| `202` | 수동·예약 급여 실행 통합 | 코드 완료 | 실제 MQTT 명령과 예약 시각 검증 |
| `203` | 급여 명령 상태·실행 결과 관리 | 코드 완료 | 연결 장애·재부팅 복구 실장 검증 |
| `204` | 센서별 자동제어 설정·정책 | 부분 완료 | boolean 입력을 `true/false`로만 제한 |
| `205` | 액추에이터 요청·급여 잠금 | 코드 완료 | 정책 조합 시나리오 검증 |
| `206` | 냉각팬·에어펌프·배수펌프 안전 제어 | 부분 완료 | GPIO 초기화 실패 복구와 실제 MOSFET 검증 |
| `207` | 자동제어 MQTT 설정·상태 발행 | 부분 완료 | 설정 적용 결과 응답 흐름 추가 |
| `208` | 센싱·자동제어·급여 메인 루프 통합 | 코드 완료 | Pico 장시간 통합 실행 검증 |
| `209` | 로컬 상태 저장·재부팅 복구 | 부분 완료 | `control_config.json` Git 제외 규칙 추가 |
| `210` | MQTT timeout·응답 대기 개선 | 부분 완료 | 단계별 timeout, ACK 기한, PINGRESP 확인 |
| `211` | 메인 루프 blocking 개선 | 부분 완료 | NTP·센서 작업 분산과 heartbeat 로그 |

---

## 3. JIRA 백로그 구조

신규 급여·자동제어 작업은 다음 구조로 정리했습니다.

```text
S15P11E205-196 [hw] Pico 급여 및 로컬 자동제어
├─ S15P11E205-197 [hw] 자동·수동 급여 펌웨어 통합
│  ├─ S15P11E205-201 PCA9685·SG90 급여기 구동 구현
│  ├─ S15P11E205-202 수동·예약 급여 실행 통합
│  └─ S15P11E205-203 급여 명령 상태 및 실행 결과 관리
├─ S15P11E205-198 [hw] 로컬 자동제어 및 액추에이터 안전 제어
│  ├─ S15P11E205-204 센서별 자동제어 설정 및 정책 구현
│  ├─ S15P11E205-205 액추에이터 요청 및 급여 잠금 관리
│  └─ S15P11E205-206 냉각팬·에어펌프·배수펌프 안전 제어
├─ S15P11E205-199 [hw] 자동제어 MQTT 및 메인 펌웨어 통합
│  ├─ S15P11E205-207 자동제어 MQTT 설정 및 장치 상태 발행
│  ├─ S15P11E205-208 센싱·자동제어·급여 메인 루프 통합
│  └─ S15P11E205-209 로컬 상태 저장 및 재부팅 복구
└─ S15P11E205-200 [hw] MQTT timeout 및 메인 루프 안정화
   ├─ S15P11E205-210 MQTT timeout 및 응답 대기 처리 개선
   └─ S15P11E205-211 메인 루프 blocking 구간 개선
```

---

## 4. 하드웨어 구성

### 4.1 센서 핀맵

| 물리 핀 | GPIO | 장치 | 용도 |
|---:|---|---|---|
| 4 | GP2 | DS18B20 | 수온 DATA |
| 6 | GP4 | ADS1115·INA3221·TCS34725 | I2C0 SDA |
| 7 | GP5 | ADS1115·INA3221·TCS34725 | I2C0 SCL |
| 11 | GP8 | 어항 정상 수위 센서 | Active-Low 입력 |
| 12 | GP9 | 어항 비정상 수위 센서 | Active-Low 입력 |
| 14 | GP10 | 담수 보충통 수위 센서 | Active-Low 입력 |
| 36 | 3V3(OUT) | 센서 공통 | 3.3V 전원 |
| 38 | GND | 센서 공통 | 공통 GND |

### 4.2 급여기·액추에이터 핀

| 물리 핀 | GPIO | 장치 | 현재 상태 |
|---:|---|---|---|
| 9 | GP6 | PCA9685 SDA | 급여 브랜치에서 사용 |
| 10 | GP7 | PCA9685 SCL | 급여 브랜치에서 사용 |
| 16 | GP12 | 배수펌프 MOSFET 입력 | 작업 트리 구현, 실장 미검증 |
| 19 | GP14 | 냉각팬 MOSFET 입력 | 작업 트리 구현, 실장 미검증 |
| 20 | GP15 | 에어펌프 MOSFET 입력 | 작업 트리 구현, 실장 미검증 |

액추에이터 코드는 `DEVICE_DRY_RUN = True`를 기본값으로 사용합니다. 외부 전원, 공통 GND, MOSFET 극성, 부하 전압을 확인하기 전에는 `False`로 변경하지 않습니다.

### 4.3 I2C 주소

| 주소 | 장치 | 상태 |
|---|---|---|
| `0x29` | TCS34725 | 확인됨 |
| `0x41` | INA3221 | 확인됨 |
| `0x48` | ADS1115 | 확인됨 |
| `0x40` | PCA9685 | 현재 코드 기본값, 실장 재확인 필요 |

상세 센서 배선은 [`docs/pico-pinmap.md`](docs/pico-pinmap.md)를 참고합니다.

---

## 5. 펌웨어 구성

```mermaid
flowchart TD
    BOOT["boot.py"] --> MAIN["main.py"]
    MAIN --> SENSOR["sensors.py"]
    SENSOR --> DRIVERS["drivers/*"]
    MAIN --> MQTT["mqtt_client.py / topics.py"]
    MAIN --> FEED["feeder.py / scheduler.py"]
    FEED --> PCA["drivers/pca9685.py"]
    FEED --> STORE["storage.py"]
    MAIN --> RUNTIME["auto_control_runtime.py"]
    RUNTIME --> POLICY["auto_control.py"]
    RUNTIME --> CONFIG["control_config.py"]
    RUNTIME --> DEVICE["device_controller.py"]
```

### 5.1 주요 파일

| 파일 | 역할 |
|---|---|
| `main.py` | 센싱, MQTT, 급여, 자동제어 메인 루프 |
| `config.py` | 핀, 센서, MQTT, 급여, 액추에이터 설정 |
| `sensors.py` | 센서 초기화·측정·상태·오류 격리 |
| `sensor_math.py` | pH 계산과 암모니아 색상 거리 계산 |
| `calibration.py` | pH·암모니아·급여 보정값 로드·저장 |
| `mqtt_client.py` | MQTT 3.1.1, QoS 0/1, 구독, 재연결 |
| `topics.py` | MQTT Topic 정의 |
| `time_utils.py` | NTP, KST 시각, ISO-8601 만료 처리 |
| `drivers/ads1115.py` | ADS1115 ADC |
| `drivers/ina3221.py` | INA3221 연결·측정 |
| `drivers/tcs34725.py` | TCS34725 색상 측정 |
| `drivers/pca9685.py` | PCA9685 PWM·서보 구동 |
| `feeder.py` | 비차단 급여 상태 머신 |
| `scheduler.py` | KST 기반 로컬 급여 예약 |
| `storage.py` | 명령·outbox JSON 저장 |
| `auto_control.py` | GPIO와 분리된 자동제어 정책 |
| `control_config.py` | 센서별 자동제어 설정 저장 |
| `device_controller.py` | DRY_RUN, GPIO 출력, 펌프 timeout |
| `auto_control_runtime.py` | 정책·GPIO·MQTT 상태 발행 통합 |

---

## 6. 센싱 데이터

### 6.1 센서 처리 원칙

- 센서 하나가 실패해도 다른 센서 측정을 계속합니다.
- 사용할 수 없는 값은 임의의 정상값 대신 `null`로 전송합니다.
- pH는 보정 완료 전 `null`로 전송합니다.
- 암모니아는 보정과 연속 판정이 완료된 단계만 전송합니다.
- INA3221은 현재 연결 상태만 확인하며 compact telemetry에는 포함하지 않습니다.
- 수위 센서는 Active-Low 입력과 debounce를 사용합니다.

### 6.2 pH 보정

SEN0161-V2 출력은 ADS1115 A0에서 읽습니다.

```text
pH 7.00 기준 전압 저장
pH 4.00 기준 전압 저장
두 기준점으로 선형 보정
```

실제 장치 보정값은 `/calibration.json`에 저장하며 Git에 커밋하지 않습니다. 형식은 [`calibration.example.json`](calibration.example.json)을 참고합니다.

### 6.3 암모니아 판정

TCS34725로 Seachem Ammonia Alert의 반응 영역을 측정하고 다음 네 단계로 판정합니다.

```text
SAFE → ALERT → ALARM → TOXIC
```

- RGB 절대값 대신 정규화된 색상 비율 사용
- 단계별 기준색 저장
- 색상 거리와 최소 margin 검사
- 연속 측정으로 단계 확정
- 미보정·저조도·불확실한 분류는 `null`

---

## 7. MQTT 규격

### 7.1 연결 설정

| 항목 | 값 |
|---|---|
| MQTT 버전 | 3.1.1 |
| Telemetry 주기 | 5초 |
| Telemetry QoS | 1 |
| Telemetry Retain | `true` |
| Keepalive | 30초 |
| 재연결 backoff | 1초부터 최대 30초 |
| 기본 socket timeout | 10초 |

### 7.2 Topic

기본 경로:

```text
smartfishtank/e205
```

| 방향 | Topic | 역할 |
|---|---|---|
| Pico → Broker | `/telemetry` | 센싱 데이터 |
| Backend → Pico | `/commands/feeder` | 수동 급여·중지 명령 |
| Backend → Pico | `/config/feeder/schedules` | 급여 예약 설정 |
| Pico → Broker | `/commands/result` | 명령 처리 결과 |
| Pico → Broker | `/status/feeder` | 급여기 상태 |
| Backend → Pico | `/control/config` | 센서별 자동제어 ON/OFF |
| Pico → Broker | `/device/cooler` | 냉각팬 상태 |
| Pico → Broker | `/device/air` | 에어펌프 상태 |
| Pico → Broker | `/device/water-pump` | 배수펌프 상태 |

### 7.3 Telemetry Payload

```json
{
  "sequence": 42,
  "measuredAt": "2026-07-30T10:00:00+09:00",
  "temperature": 25.0,
  "ph": 8.2,
  "waterLevel": {
    "tankNormal": true,
    "tankAbnormal": false,
    "freshwaterAvailable": true
  },
  "ammonia": "SAFE"
}
```

### 7.4 수동 급여 명령 예시

```json
{
  "commandId": "feed-20260731-001",
  "action": "FEED",
  "source": "MANUAL",
  "durationMs": 700,
  "expiresAt": "2026-07-31T18:00:00+09:00"
}
```

### 7.5 예약 급여 설정 예시

```json
{
  "configVersion": 1,
  "schedules": [
    {
      "scheduleId": "morning",
      "enabled": true,
      "time": "08:30",
      "daysOfWeek": [1, 2, 3, 4, 5, 6, 7],
      "durationMs": 700
    }
  ]
}
```

요일은 ISO 번호를 사용합니다.

```text
1=월요일, 2=화요일, ... 7=일요일
```

### 7.6 자동제어 설정 예시

```json
{
  "autoControl": {
    "temperature": true,
    "ph": true,
    "ammonia": true,
    "waterLevel": true
  }
}
```

첫 부팅 기본값은 모두 `false`입니다. 이전에 저장된 정상 설정이나 retained 설정을 받은 후에만 정책을 활성화합니다.

---

## 8. 급여 기능

### 8.1 동작 순서

```text
명령 수신 또는 예약 시각 도달
→ commandId·만료·중복·busy 검사
→ PCA9685 채널에 ACTIVE 각도 출력
→ 설정 시간 동안 FEEDING
→ IDLE 각도로 복귀
→ 채널 OFF
→ 결과·상태 저장 및 MQTT 발행
```

### 8.2 안전 처리

- 부팅만으로 서보를 움직이지 않음
- PCA9685 주소가 스캔되지 않으면 구동하지 않음
- 유효 범위를 벗어난 급여 시간 거부
- 처리한 `commandId`의 중복 실행 방지
- retained 명령 실행 거부
- 만료 명령 실행 거부
- 급여 중 추가 명령 거부
- 급여 중 재연결·장시간 센서 측정 제한
- 종료 시 IDLE 복귀 후 PWM 채널 OFF

---

## 9. 로컬 자동제어

### 9.1 정책

| 센서 | 판단 | 장치 | 급여 잠금 |
|---|---|---|---|
| 수온 | 상한·하한과 히스테리시스 | 냉각팬 | 장시간 고온 시 |
| pH | 낮은 pH와 회복 구간 | 에어펌프 | 장시간 저 pH 시 |
| 암모니아 | `ALERT` 이상 연속 확인 | 에어펌프 | 위험 단계 확정 시 |
| 수위 | 정상·비정상 수위 조합 | 배수펌프 | 직접 잠금 없음 |

### 9.2 안전 원칙

- 정책 계산과 GPIO 출력을 분리
- 기본값 `DEVICE_DRY_RUN = True`
- 부팅 시 모든 출력 OFF
- 배수펌프 최대 연속 동작 시간 제한
- timeout 후 수위 위험 신호가 해제될 때까지 재가동 방지
- DRY_RUN에서는 실제 장치 상태 MQTT 발행 금지
- 센서별 자동제어가 꺼지면 해당 요청과 급여 잠금 해제

---

## 10. 실행 준비

### 10.1 비밀정보 설정

[`secrets.example.py`](secrets.example.py)를 복사해 로컬 `secrets.py`를 만듭니다.

```powershell
Copy-Item secrets.example.py secrets.py
```

다음 값을 실제 환경에 맞게 설정합니다.

```python
WIFI_SSID = "..."
WIFI_PASSWORD = "..."
MQTT_HOST = "..."
MQTT_PORT = 1883
MQTT_USERNAME = "..."
MQTT_PASSWORD = "..."
```

`secrets.py`는 절대 커밋하지 않습니다.

### 10.2 실행

필요한 파일을 Pico에 복사한 뒤 `main.py`를 실행합니다. `boot.py`와 `main.py`를 장치 루트에 두면 재부팅 시 자동 실행할 수 있습니다.

---

## 11. 로컬 상태와 보안

다음 파일은 장치별 비밀정보·보정값·실행 상태이므로 Git에 커밋하지 않습니다.

```text
secrets.py
.env
.env.*
calibration.json
feeder_schedules.json
processed_commands.json
scheduler_state.json
critical_outbox.json
control_config.json
```

---

## 12. 검증 결과

현재까지 수행한 검증:

- 저장소 Python 파일 24개 정적 구문 검사 통과
- 급여 브랜치 관련 Python 파일 11개 구문 검사 통과
- PCA9685 드라이버 스모크 테스트 통과
- 급여 상태 `FEEDING → RETURNING → IDLE` 전환 테스트 통과
- 예약 설정 저장·재로드 테스트 통과
- 처리 명령 저장·재로드 테스트 통과
- 중요 결과 outbox 저장·flush 테스트 통과
- `git diff --check` 통과
- 금지 파일이 급여 커밋에 포함되지 않았음을 확인

아직 수행하지 못한 검증:

- 실제 Pico 2 W 장시간 구동
- 실제 PCA9685 I2C 주소 확정
- SG90 각도·급여 시간·급여량 보정
- 실제 팬·에어펌프·배수펌프 MOSFET 출력
- 재부팅·전원 차단 중 JSON 상태 파일 복구
- 자동제어 센서 조합별 장시간 시나리오

---
