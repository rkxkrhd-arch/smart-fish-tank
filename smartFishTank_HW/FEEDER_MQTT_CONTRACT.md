# Smart Fish Tank 급여기 MQTT 계약

> 대상 장치: Raspberry Pi Pico 2 W
> Aquarium ID: `e205`
> Backend와 Pico 간 급여 설정·자동급여·수동급여 계약

## 1. 급여 설정

### Topic

```text
smartfishtank/e205/config/feeder/schedules
```

### 방향 및 MQTT 설정

```text
Backend → Pico
QoS 1
Retain true
```

### Payload

```json
{
  "configVersion": 2000000001,
  "schedules": [
    {
      "time": "18:00",
      "targetGrams": 0.5
    }
  ]
}
```

### 필드 설명

| 필드 | 설명 |
|---|---|
| `configVersion` | Pico에 저장된 이전 값보다 큰 양의 정수 |
| `schedules` | 급여 설정 배열, 최대 1개 |
| `time` | `HH:MM` 형식의 한국 시간 |
| `targetGrams` | 한 번에 급여할 사료량(g) |

다음 필드는 사용하지 않습니다.

```text
scheduleId
daysOfWeek
durationSec
type
issuedAt
```

백엔드는 급여 시간을 초로 환산하지 않고 `targetGrams`를 전달합니다. 실제 서보 작동 시간은 Pico가 장치에 저장된 `gramsPerSecond` 보정값으로 계산합니다.

`configVersion`이 현재 Pico에 저장된 값과 같거나 작으면 다음 사유로 설정이 거부됩니다.

```text
STALE_CONFIG_VERSION
```

## 2. 자동급여 ON/OFF

### Topic

```text
smartfishtank/e205/control/config
```

### 방향 및 MQTT 설정

```text
Backend → Pico
QoS 1
Retain true
```

### 자동급여 ON

```json
{
  "feeder": true
}
```

### 자동급여 OFF

```json
{
  "feeder": false
}
```

### 주의사항

- 자동급여를 꺼도 저장된 시간과 `targetGrams`는 삭제하지 않습니다.
- 자동급여 OFF를 위해 `schedules: []`를 보내면 안 됩니다.
- `schedules: []`를 보내면 저장된 급여량도 삭제되어 수동 급여가 불가능해집니다.
- `feeder: false`는 예약 급여 실행만 막습니다.
- 수동 급여는 `feeder: false` 상태에서도 가능합니다.

## 3. 수동 급여

### Topic

```text
smartfishtank/e205/commands/feeder
```

### 방향 및 MQTT 설정

```text
Backend → Pico
QoS 1
Retain false
```

### Payload

```json
{
  "commandId": "feed-20260804-001",
  "action": "FEED"
}
```

수동 급여 명령에는 급여량을 넣지 않습니다. Pico가 급여 설정에 저장된 `targetGrams`를 사용합니다.

다음 필드는 보내지 않습니다.

```text
targetGrams
amountGrams
durationMs
durationSec
type
```

각 명령의 `commandId`는 고유해야 합니다. 동일한 `commandId`를 다시 보내면 중복 명령으로 거부됩니다.

## 4. 급여 중지

### Topic

```text
smartfishtank/e205/commands/feeder
```

### 방향 및 MQTT 설정

```text
Backend → Pico
QoS 1
Retain false
```

### Payload

```json
{
  "commandId": "stop-20260804-001",
  "action": "STOP"
}
```

현재 진행 중인 급여를 중단합니다.

## 5. 수동 급여 결과

### Topic

```text
smartfishtank/e205/commands/result
```

### 방향 및 MQTT 설정

```text
Pico → Backend
QoS 1
Retain false
```

### 성공 Payload

```json
{
  "commandId": "feed-20260804-001",
  "success": true
}
```

### 실패 Payload

```json
{
  "commandId": "feed-20260804-001",
  "success": false,
  "reason": "SCHEDULE_NOT_CONFIGURED"
}
```

결과는 수동 `FEED`와 `STOP` 명령에 대해서만 전송합니다. 예약 급여 실행 결과는 별도 MQTT 결과로 전송하지 않습니다.

## 6. 사용하지 않는 기존 토픽

```text
smartfishtank/e205/status/feeder
```

현재 펌웨어에서는 위 토픽을 사용하지 않습니다. 백엔드에서 확인한 `dryRun: true`, `pca9685Connected: false` 값은 이전 펌웨어가 남긴 retained 메시지입니다.

현재 실제 장치 설정은 다음과 같습니다.

```text
PCA9685 주소: 0x60
FEEDER_DRY_RUN: false
시작 각도: 140°
급여 각도: 130°
```

백엔드에서는 기존 `/status/feeder` 구독과 Payload 매핑을 제거할 수 있습니다.

## 7. 전체 Topic 요약

| Topic | 방향 | QoS | Retain | 용도 |
|---|---|:-:|:-:|---|
| `smartfishtank/e205/config/feeder/schedules` | Backend → Pico | 1 | true | 급여 시간·급여량 저장 |
| `smartfishtank/e205/control/config` | Backend → Pico | 1 | true | 자동급여 ON/OFF |
| `smartfishtank/e205/commands/feeder` | Backend → Pico | 1 | false | 수동 급여·중지 |
| `smartfishtank/e205/commands/result` | Pico → Backend | 1 | false | 수동 명령 성공·실패 |
