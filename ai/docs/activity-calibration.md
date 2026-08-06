# 활동량 계산 및 P95 보정

## 계산 방식

활동량은 최근 분석 구간에서 동일한 ByteTrack 개체가 유효하게 추적된
시간만 사용해 계산한다.

```text
평균 정규화 속도
= 보정된 정규화 이동 거리 합 / 유효 추적 시간 합

activityLevel
= clip(round(평균 정규화 속도 / 활동량 100 기준 속도 * 100), 0, 100)
```

다음 구간의 이동 거리는 0으로 처리하되, 정상적으로 추적된 시간은 분모에
포함한다.

- `MIN_NORMALIZED_SPEED`보다 느린 움직임: 검출 박스의 미세 흔들림으로 처리
- `MAX_NORMALIZED_SPEED`보다 빠른 움직임: 반사체 전환 또는 추적 튐으로 처리

추적 ID가 바뀌거나 `MAX_TRACK_GAP_SECONDS`를 초과한 구간은 유효 추적
시간에서도 제외한다.

## P95를 활동량 80으로 보정

정상 행동 데이터의 평균 정규화 속도 P95를 활동량 80에 대응시킨다.

```text
활동량 100 기준 속도 = P95 속도 / 0.8
```

환경변수 예시는 다음과 같다.

```env
ACTIVITY_P95_SPEED=0.086
ACTIVITY_P95_TARGET_LEVEL=80
```

애플리케이션은 위 설정으로 다음 값을 내부 계산한다.

```text
0.086 / 0.8 = 0.1075
```

`ACTIVITY_P95_SPEED`가 비어 있으면 이전 버전과의 호환을 위해
`ACTIVITY_SPEED_FOR_100` 값을 사용한다.

## 기존 JSONL 파일로 임시 보정

기존 파일에 `activityLevel`만 있고 당시 100점 기준이 `0.20`이었다면 다음
명령으로 속도를 근사 복원할 수 있다.

```bash
python3 -m app.analytics.calibration \
  data/activity/vision-2026-08-05.jsonl \
  --source-speed-for-100 0.20 \
  --target-activity-level 80
```

출력된 `ACTIVITY_P95_SPEED`와 `ACTIVITY_P95_TARGET_LEVEL`을 `.env`에
반영한다. `activityLevel`은 정수로 반올림된 값이므로 이 방식은 임시
보정용이다.

향후 JSONL에 `averageNormalizedSpeed`를 저장한 경우에는 원본 스케일을
지정하지 않는다.

```bash
python3 -m app.analytics.calibration \
  data/activity/vision-2026-08-06.jsonl \
  --target-activity-level 80
```

활동량 계산 로직, 모델, 추적 설정, 카메라 위치 또는 추론 FPS를 변경하면
정상 데이터를 다시 수집해 P95를 재계산한다.

## LOW/NORMAL/HIGH 상태

MQTT 페이로드의 `abnormalBehavior` 필드명은 유지하고 값을 문자열 상태로
전송한다.

```json
{
  "activityLevel": 42,
  "abnormalBehavior": "NORMAL",
  "detectedAt": "2026-08-06T10:30:00.000+09:00"
}
```

`detectedAt`과 하트비트의 `sentAt`은 모두 한국 표준시(KST, UTC+09:00)로
전송한다. 내부 추적 시간 계산은 UTC를 유지하며, JSON 직렬화 시점에만
한국시간으로 변환한다.

상태 후보가 설정된 시간 이상 지속될 때만 상태를 변경한다.

```env
LOW_ACTIVITY_THRESHOLD=5
LOW_ACTIVITY_DURATION_SECONDS=30
HIGH_ACTIVITY_THRESHOLD=90
HIGH_ACTIVITY_DURATION_SECONDS=30
NORMAL_RECOVERY_SECONDS=15
```

- 신뢰할 수 없는 검출: `NORMAL`
- 하한 이하가 지속됨: `LOW`
- 상한 이상이 지속됨: `HIGH`
- 정상 범위가 회복 시간 이상 지속됨: `NORMAL`

MQTT 모드에서는 미탐지 상태의 `NORMAL`도 실제 전송되도록 다음 설정을
사용한다.

```env
PUBLISH_WHEN_UNRELIABLE=true
```
