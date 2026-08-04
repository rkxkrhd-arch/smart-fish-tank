# Raspberry Pi Pico 2 W 핀맵

## 1. 문서 기준

- 보드: Raspberry Pi Pico 2 W / Pico 2 WH
- 기준 방향: USB 단자가 위쪽이고 부품이 보이는 면을 정면으로 둔 상태
- 펌웨어: 센싱·자동제어 통합 펌웨어 `v6.1.0-water-quality-control`
- 공통 센서 전원: Pico 물리 36번 `3V3(OUT)`
- 공통 GND: Pico 물리 38번 `GND`
- 수위 센서 구성: 어항 정상 수위, 어항 비정상 수위, 담수 보충통 수위
- GP12 워터펌프, GP15 에어펌프, GP3 냉각팬은 Active-High로 제어
- 급여기 SG90 실출력과 예약·수동 급여 통합

---

## 2. 최종 활성 핀맵

| 물리 핀 | GPIO | 연결 장치 | 장치 단자 | 용도 |
|---:|---|---|---|---|
| 4번 | GP2 | DS18B20 | DATA | 어항 수온 측정 |
| 6번 | GP4 | ADS1115·INA3221·TCS34725 | SDA | I2C0 데이터 공통선 |
| 7번 | GP5 | ADS1115·INA3221·TCS34725 | SCL | I2C0 클록 공통선 |
| 11번 | GP8 | 어항 정상 수위 센서 | 센서 한쪽 선 | 정상 수위 감지 |
| 12번 | GP9 | 어항 비정상 수위 센서 | 센서 한쪽 선 | 비정상·과수위 감지 |
| 14번 | GP10 | 담수 보충통 수위 센서 | 센서 한쪽 선 | 담수 보유 여부 감지 |
| 16번 | GP12 | 워터펌프 MOSFET | IN | 저수위 담수 보충 |
| 20번 | GP15 | 에어펌프 MOSFET | IN | pH·암모니아 대응 |
| 5번 | GP3 | 냉각팬 MOSFET | IN | 고수온 냉각 |
| 36번 | 3V3(OUT) | 센서 공통 전원 | VCC·VDD | 3.3V 전원 공급 |
| 38번 | GND | 전체 센서 공통 GND | GND | 공통 기준 전위 |

---

## 3. 장치별 연결

### 3.1 DS18B20 수온 센서

| 센서 선 | Pico 연결 | 물리 핀 |
|---|---|---:|
| 빨간색 VCC | 3V3(OUT) | 36번 |
| 검은색 GND | 공통 GND | 38번 |
| 노란색 DATA | GP2 | 4번 |

```text
DS18B20 빨강  → Pico 36번 3V3(OUT)
DS18B20 검정  → Pico 38번 GND
DS18B20 노랑  → Pico 4번 GP2
```

현재 제품이 풀업 저항 내장형이면 별도 4.7kΩ 저항을 추가하지 않는다.

---

### 3.2 I2C 공통 배선

ADS1115, INA3221, TCS34725는 GP4·GP5를 함께 사용한다.

```text
Pico 6번 GP4 SDA
├─ ADS1115 SDA
├─ INA3221 SDA
└─ TCS34725 SDA

Pico 7번 GP5 SCL
├─ ADS1115 SCL
├─ INA3221 SCL
└─ TCS34725 SCL
```

전원 배선:

```text
Pico 36번 3V3
├─ ADS1115 VDD
├─ INA3221 VCC
└─ TCS34725 VCC

Pico 38번 GND
├─ ADS1115 GND
├─ INA3221 GND
└─ TCS34725 GND
```

---

### 3.3 현재 확인된 I2C 주소

| 주소 | 장치 | 상태 |
|---|---|---|
| `0x29` | TCS34725 컬러 센서 | 사용 |
| `0x41` | INA3221 전압·전류 센서 | 인식됨 |
| `0x48` | ADS1115 ADC | 사용 |

정상 I2C 스캔 예시:

```text
I2C0: ['0x29', '0x41', '0x48']
```

INA3221은 현재 MQTT 최소 Payload에서 전압·전류값을 전송하지 않으며, 모듈 연결 확인용으로만 유지한다.

---

### 3.4 SEN0161-V2 pH 센서

SEN0161-V2는 Pico에 직접 연결하지 않고 ADS1115를 거쳐 측정한다.

```text
SEN0161-V2 PO/AOUT → ADS1115 A0
SEN0161-V2 VCC     → 센서 3.3V 공통 레일
SEN0161-V2 GND     → 센서 GND 공통 레일
```

ADS1115 연결:

```text
ADS1115 SDA → Pico 6번 GP4
ADS1115 SCL → Pico 7번 GP5
ADS1115 VDD → Pico 36번 3V3
ADS1115 GND → Pico 38번 GND
```

`ph_calibrate.py`에서 pH 7.00·4.00 순서로 2점 보정을 완료하기 전에는 MQTT의 `ph` 값이 `null`로 전송된다.

---

### 3.5 TCS34725 암모니아 색상 센서

```text
TCS34725 SDA → Pico 6번 GP4
TCS34725 SCL → Pico 7번 GP5
TCS34725 VCC → Pico 36번 3V3
TCS34725 GND → Pico 38번 GND
```

Seachem Ammonia Alert 가운데 반응 원판의 색상을 읽어 다음 단계로 분류한다.

```text
SAFE
ALERT
ALARM
TOXIC
```

보정 또는 연속 판정이 완료되지 않은 경우 MQTT의 `ammonia` 값은 `null`이다.

---

### 3.6 수위 센서 3개

5CFS-YZ-1 수위 센서는 각 센서의 한 선을 GPIO에, 나머지 선을 공통 GND에 연결한다.

| 센서 | GPIO 연결 | 물리 핀 | 나머지 선 |
|---|---|---:|---|
| 어항 정상 수위 | GP8 | 11번 | Pico 38번 공통 GND |
| 어항 비정상 수위 | GP9 | 12번 | Pico 38번 공통 GND |
| 담수 보충통 수위 | GP10 | 14번 | Pico 38번 공통 GND |

```text
어항 정상 수위
한쪽 선 → Pico 11번 GP8
나머지  → Pico 38번 GND

어항 비정상 수위
한쪽 선 → Pico 12번 GP9
나머지  → Pico 38번 GND

담수 보충통 수위
한쪽 선 → Pico 14번 GP10
나머지  → Pico 38번 GND
```

현재 코드는 내부 풀업과 Active-Low 입력을 사용한다.

| GPIO 원시값 | MQTT 값 | 의미 |
|---:|---|---|
| `0` | `true` | 센서 접점 닫힘·감지 |
| `1` | `false` | 센서 접점 열림·미감지 |

현재 자동 보충 정책은 두 어항 센서가 모두 `false`이고 `freshwaterAvailable=true`이면 저수위 보충을 시작한다. 보충펌프가 켜지면 `tankNormal=true` 또는 `freshwaterAvailable=false`가 될 때까지 계속 작동한다. 작동 중 `tankAbnormal` 값은 펌프를 끄지 않는다.

| tankNormal | tankAbnormal | 판정 | 보충펌프 |
|---|---|---|---|
| `false` | `false` | 저수위 | 연속 확인 후 ON |
| `true` | `false` | 정상 센서 도달 | OFF |
| `true` | `true` | 정상 수위 | OFF |
| `false` | `true` | 시작 조건 불충족 | 이미 작동 중이면 유지 |

정상 어항 상태 예시:

```json
{
  "tankNormal": true,
  "tankAbnormal": true,
  "freshwaterAvailable": true
}
```

---

## 4. 자동제어 출력 핀

| 물리 핀 | GPIO | 장치 | 출력 극성 | 부팅 상태 |
|---:|---|---|---|---|
| 16번 | GP12 | 담수 보충펌프 MOSFET | Active-High | OFF |
| 20번 | GP15 | 에어펌프 MOSFET | Active-High | OFF |
| 5번 | GP3 | 냉각팬 MOSFET | Active-High | OFF |

세 GPIO는 펌웨어 시작 시 센서와 네트워크를 초기화하기 전에 먼저 OFF로 설정된다. GP3는 현재 센서·I2C·급여기 핀과 충돌하지 않는다.

GP6·GP7은 PCA9685 급여기용 I2C1 핀으로 예약되어 있다. 현재 `FEEDER_DRY_RUN=false`이므로 `main.py`의 예약·수동 급여가 SG90을 실제로 움직인다.

현재 펌웨어의 PCA9685 기본 주소는 다음과 같다.

```text
PCA9685 장치 주소: 0x60
```

부팅 시에는 서보가 움직이지 않도록 채널을 OFF로 초기화하며, 유효한 예약 또는 수동 급여 명령이 있을 때만 PCA9685 출력을 사용한다.

---

## 5. 공통 전원 레일

브레드보드를 사용할 경우 다음처럼 구성한다.

```text
Pico 36번 3V3(OUT)
→ 브레드보드 + 레일
→ 3.3V 센서 VCC·VDD 공통 연결

Pico 38번 GND
→ 브레드보드 - 레일
→ 모든 센서 GND 및 수위 센서 공통선 연결
```

### 연결 금지

```text
외부 5V +  → Pico 36번 3V3 연결 금지
외부 12V + → Pico 36번 3V3 연결 금지
5V +와 12V + 공통 연결 금지
외부 전원의 +와 GND를 같은 WAGO에 연결 금지
```

센서용 3.3V와 외부 5V·12V 전원은 플러스 회로를 각각 분리한다.

---

## 6. MQTT 센서 Payload 대응

현재 핀에서 측정한 값은 아래 필드로 전송한다.

| 센서 | MQTT 필드 |
|---|---|
| DS18B20 | `temperature` |
| SEN0161-V2 + ADS1115 | `ph` |
| 어항 정상 수위 | `waterLevel.tankNormal` |
| 어항 비정상 수위 | `waterLevel.tankAbnormal` |
| 담수 보충통 수위 | `waterLevel.freshwaterAvailable` |
| TCS34725 + Seachem Alert | `ammonia` |

Topic:

```text
smartfishtank/e205/telemetry
```

전송 주기:

```text
5초
```

Payload 예시:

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

---

## 7. 최종 번호 요약

```text
4번  / GP2  : DS18B20 DATA

6번  / GP4  : ADS1115·INA3221·TCS34725 SDA
7번  / GP5  : ADS1115·INA3221·TCS34725 SCL

11번 / GP8  : 어항 정상 수위
12번 / GP9  : 어항 비정상 수위
14번 / GP10 : 담수 보충통 수위

16번 / GP12 : 워터펌프 MOSFET
20번 / GP15 : 에어펌프 MOSFET
5번  / GP3  : 냉각팬 MOSFET

36번 / 3V3(OUT) : 센서 3.3V 공통
38번 / GND      : 전체 센서 공통 GND
```

---

## 8. 출력 안전 조건

- 세 MOSFET 출력은 Active-High이며 GPIO Low가 OFF다.
- 현재 실장 시험을 위해 온도·pH·암모니아·수위 자동제어 기본값은 모두 활성화되어 있다.
- 기존 `control_config.json` 또는 MQTT retained 설정이 있으면 저장된 값이 기본값보다 우선한다.
- 저장된 자동제어 설정이 있어도 첫 유효 센서 판정 전에는 ON 요청을 만들지 않는다.
- 워터펌프는 `tankNormal=false`, `tankAbnormal=false`가 연속 확인되면 동작한다.
- `freshwaterAvailable=false`이면 보충통이 비었다고 판단하여 워터펌프를 즉시 정지한다.
- 시작 전에는 `tankNormal=false`, `tankAbnormal=false`가 모두 확인되어야 한다.
- 작동을 시작한 뒤에는 `tankNormal=true` 또는 `freshwaterAvailable=false`가 확인되면 즉시 정지한다.
- 염도 센서가 없으므로 비중값으로 워터펌프를 제어하지 않는다.
