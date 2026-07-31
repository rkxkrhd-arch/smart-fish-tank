# AGENTS.md

## 1. 프로젝트 범위

이 저장소는 Smart Fish Tank의 Raspberry Pi Pico 2 W 기반 센싱 펌웨어를 관리한다.

현재 범위:

- DS18B20 수온 측정
- SEN0161-V2 + ADS1115 pH 측정
- TCS34725 암모니아 색상 판정
- INA3221 연결 확인
- 수위 센서 3개 입력
- MQTT 센싱 데이터 전송
- Wi-Fi·MQTT 재연결
- 센싱 전용 펌웨어 정리
- Mosquitto 설정은 별도 서버 저장소에서 관리
- 프론트 MQTT WebSocket 연결은 프론트 저장소에서 관리

외부 전원 배선, WAGO 구성, 부품 구매 작업은 현재 JIRA·Git 작업 범위에서 제외한다.

---

## 2. JIRA 규칙

- 프로젝트 키: `S15P11E205`
- 제목 형식: `[담당] 작업명`
- 담당 표기: `[hw]`, `[fe]`, `[be]`, `[ai]`
- 이슈 구조: `Epic → Story → 일반 Task`
- `Sub-task`는 절대 생성하지 않는다.
- 세부 작업은 실제 일반 `Task` 이슈로 생성한다.
- Epic과 Story는 Parent 또는 Epic Link로 연결한다.
- 일반 Task는 Story와 `Relates to` 링크로 연결한다.
- Task 설명 첫 줄에는 `관련 Story: STORY-KEY`를 기록한다.
- 같은 제목과 같은 유형의 기존 이슈는 재사용한다.
- 중복 이슈와 중복 링크를 생성하지 않는다.
- 상태, 담당자, 우선순위, Sprint, 기한, Story Point를 임의로 설정하지 않는다.
- 이슈를 임의로 Done 처리하지 않는다.
- Worklog를 임의로 생성하지 않는다.

---

## 3. Git 작업 단위

- 브랜치와 Merge Request는 Story 단위로 생성한다.
- Epic 단위 브랜치를 만들지 않는다.
- Task 단위 브랜치를 만들지 않는다.
- 한 Story에 필요한 커밋은 하나 이상일 수 있다.
- 다른 Story의 변경사항을 한 커밋에 섞지 않는다.
- 같은 파일에 여러 Story 변경이 섞이면 `git add -p`를 사용한다.

---

## 4. 브랜치 규칙

기준 브랜치:

1. `develop`
2. `master`는 사용자 요청 없이 사용하거나 변경하지 않는다.

형식:

```text
{담당}-{작업분야}/{JIRA-KEY}-{영문-kebab-case}
```

담당:

```text
be
fe
ai
hw
```

작업 분야:

```text
feature
docs
test
refactor
fix
chore
```

예시:

```text
hw-feature/S15P11E205-101-sensor-drivers
hw-fix/S15P11E205-102-mqtt-reconnect
hw-docs/S15P11E205-103-repository-rules
fe-feature/S15P11E205-104-mqtt-websocket
```

---

## 5. 커밋 메시지 규칙

형식:

```text
[{담당}-{작업분야}] {한글 요약} (JIRA-KEY)
```

예시:

```text
[hw-feature] MicroPython 센서 드라이버 구현 (S15P11E205-101)
[hw-fix] MQTT 자동 재연결 처리 개선 (S15P11E205-102)
```

커밋 전 확인:

```bash
git status --short
git diff
git diff --cached
```

필수 규칙:

- 변경한 Story 관련 파일만 스테이징한다.
- `git add .`를 기본값으로 사용하지 않는다.
- 필요한 파일을 명시하거나 `git add -p`를 사용한다.
- 커밋 전 `git diff --cached`를 확인한다.
- 커밋 후 `git status --short`를 확인한다.
- 기존 커밋을 amend하지 않는다.
- rebase와 force push를 수행하지 않는다.

---

## 6. Merge Request 규칙

제목:

```text
[{담당}-{작업분야}] {한글 제목} (JIRA-KEY)
```

본문:

```markdown
## 작업 내용

## 연결된 Task

- TASK-KEY 작업명

## 변경 파일

## 테스트 결과

## 참고사항

## JIRA

- Story: STORY-KEY
- Tasks: TASK-KEY 목록
```

- Assignee는 작업자로 설정한다.
- Reviewer는 계정을 확인할 수 있을 때만 지정한다.
- 팀 규칙에 따라 2명 이상 승인이 필요하다.
- 사용자 요청 없이 Merge하지 않는다.

---

## 7. 커밋 금지 파일

```text
secrets.py
.env
.env.*
calibration.json
feeder_schedules.json
processed_commands.json
scheduler_state.json
critical_outbox.json
mosquitto/config/passwords
mosquitto/config/passwords.bak-*
```

다음 정보가 포함된 파일도 커밋하지 않는다.

- Wi-Fi 비밀번호
- MQTT 비밀번호
- API Key
- Access Token
- 개인 서버 인증정보
- 실제 장치 보정값
- 실행 중 생성되는 상태값

권장 예시 파일:

```text
secrets.example.py
calibration.example.json
.env.example
```

---

## 8. 현재 핀 구성

```text
물리 4번  / GP2  : DS18B20 DATA
물리 6번  / GP4  : I2C0 SDA
물리 7번  / GP5  : I2C0 SCL
물리 11번 / GP8  : 어항 정상 수위
물리 12번 / GP9  : 어항 비정상 수위
물리 14번 / GP10 : 담수 보충통 수위
물리 36번 / 3V3  : 센서 공통 전원
물리 38번 / GND  : 센서 공통 GND
```

I2C 주소:

```text
0x29 : TCS34725
0x41 : INA3221
0x48 : ADS1115
```

---

## 9. MQTT 규격

Topic:

```text
smartfishtank/e205/telemetry
```

설정:

```text
전송 주기: 5초
QoS: 1
Retain: true
```

Payload:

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

## 10. Story별 기본 파일 범위

### MicroPython 센서 드라이버 구성

```text
drivers/__init__.py
drivers/ads1115.py
drivers/ina3221.py
drivers/tcs34725.py
sensors.py 관련 부분
config.py 관련 부분
```

### 센서 오류 처리

```text
sensors.py 관련 부분
main.py 관련 부분
config.py 관련 부분
```

### 센싱 전용 펌웨어 정리

```text
main.py 관련 부분
config.py 관련 부분
topics.py 관련 부분
boot.py 관련 부분
drivers/pca9685.py
feeder.py
feeder_test.py
scheduler.py
storage.py
```

### 저장소 작업 규칙 구성

```text
AGENTS.md
.gitignore
secrets.example.py
calibration.example.json
```

### pH 센서 보정

```text
calibration.py 관련 부분
sensor_math.py 관련 부분
sensors.py 관련 부분
config.py 관련 부분
calibration.example.json
```

### 암모니아 색상 판정

```text
ammonia_calibrate.py
sensor_math.py 관련 부분
calibration.py 관련 부분
sensors.py 관련 부분
config.py 관련 부분
```

### 센싱 데이터 MQTT 전송

```text
mqtt_client.py 관련 부분
topics.py 관련 부분
time_utils.py
main.py 관련 부분
config.py 관련 부분
boot.py 관련 부분
```

### MQTT Payload 최소화

```text
main.py Payload 관련 부분
topics.py 관련 부분
config.py 관련 부분
```

### MQTT 재연결 처리

```text
mqtt_client.py 재연결 관련 부분
main.py 관련 부분
config.py 관련 부분
```

Mosquitto Story는 Mosquitto 서버 저장소에서 처리한다.

프론트 WebSocket Story는 프론트 저장소에서 처리한다.

---

## 11. 금지 명령

사용자 승인 없이 실행하지 않는다.

```bash
git reset --hard
git clean -fd
git checkout -- .
git restore .
git rebase
git commit --amend
git push --force
git push --force-with-lease
```

---

## 12. 결과 보고

```markdown
## 작업 결과

- JIRA Story:
- 연결된 Task:
- 브랜치:
- 커밋:
- 커밋 해시:
- Merge Request:
- 변경 파일:
- 제외 파일:
- 실행한 테스트:
- 테스트 결과:
- 남은 작업:
```
