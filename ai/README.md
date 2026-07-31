# Smart Fish Tank AI

Jetson에서 영상 입력을 받아 YOLO26n과 ByteTrack으로 흰동가리를 추적하고,
활동량과 이상행동 유무를 5초마다 MQTT로 발행하는 애플리케이션의 스켈레톤이다.

## 처리 흐름

```text
MP4 / USB / RTSP
  -> YOLO26n
  -> ByteTrack
  -> 최근 60초 활동량
  -> 이상행동 유무
  -> MQTT smartfishtank/{tankKey}/ai
```

백엔드 전송 형식은 현재 합의된 필드만 포함한다.

```json
{
  "tankId": 1,
  "detectedAt": "2026-07-29T06:30:05.000Z",
  "activityLevel": 42,
  "abnormalBehavior": false,
  "model": "yolo26n-fish-v5",
  "correlationId": "79574a64-0545-4d12-b98e-d31467f179d5"
}
```

`objectCount`와 `behaviorNote`는 보내지 않는다.

## 디렉터리

```text
app/
  vision/       영상 입력, YOLO, ByteTrack
  analytics/    활동량, 이상행동 판정
  messaging/    MQTT 토픽, 스키마, 클라이언트
  health/       Jetson heartbeat
models/         best.pt 또는 best.engine
tests/          외부 장비 없이 실행할 단위 테스트
```

## 준비

1. 학습한 모델을 `models/best.pt`에 복사한다.
2. `.env.example`을 `.env`로 복사한다.
3. `TANK_ID`, MQTT 비밀번호, 카메라 입력을 실제 값으로 변경한다.
4. Jetson 컨테이너에 이미 설치된 CUDA 대응 PyTorch, Ultralytics, OpenCV를 사용한다.

Jetson에서 일반 PyPI용 PyTorch를 다시 설치하면 CUDA 빌드가 덮어써질 수 있으므로
`requirements.txt`에는 Jetson 이미지가 제공하지 않는 경량 의존성만 둔다.

## 실행

`ai` 디렉터리에서 실행한다.

```bash
python3 -m app.main
```

Docker Compose를 사용할 때는 다음과 같이 실행한다.

```bash
docker compose up --build
```

기본 Docker 베이스 이미지는 예시다. 팀에서 검증한 JetPack 6/Ultralytics 이미지를
사용한다면 `AI_BASE_IMAGE`로 덮어쓴다.

## 분석 정책

- 카메라 프레임을 가능한 추론 속도로 처리한다.
- 최근 60초 위치 기록으로 활동량을 계산한다.
- 계산 결과는 5초마다 갱신한다.
- 탐지 비율이 낮은 구간은 기본적으로 발행하지 않는다.
- 탐지 신뢰도가 낮으면 이상행동 상태와 저활동 누적 시간을 초기화한다.
- 낮은 활동량이 일정 시간 지속될 때만 이상행동으로 전환한다.
- 정상 활동이 일정 시간 유지되어야 정상 상태로 복귀한다.

`activityLevel`의 0~100 변환 기준과 이상행동 임계값은 실제 어항 영상을 수집한
후 조정해야 한다.

## 영상 입력 복구

- MP4 파일의 끝은 정상 종료로 처리한다.
- 실시간 입력은 별도 스레드에서 계속 디코딩하고 최신 프레임 하나만 보관한다.
- YOLO는 최신 프레임만 가져가므로 추론이 느려도 영상 지연이 누적되지 않는다.
- USB 카메라와 RTSP 같은 실시간 입력은 일시적인 프레임 오류를 짧게 재시도한다.
- 연속 실패 횟수가 `VIDEO_READ_FAILURE_THRESHOLD`에 도달하면 영상 입력을 닫고
  `VIDEO_RECONNECT_DELAY_SECONDS` 간격으로 다시 연결한다.
- 영상 재연결 중에도 MQTT 연결과 하트비트 스레드는 유지한다.
- RTSP는 `OPENCV_FFMPEG_CAPTURE_OPTIONS=rtsp_transport;tcp` 사용을 권장한다.

## 테스트

외부 카메라, 모델, MQTT 없이 실행할 수 있다.

```bash
python3 -m unittest discover -s tests -v
```
