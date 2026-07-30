-- =====================================================================
-- V20260730_1 — vision_result 이상행동 컬럼 DROP + 중복 방지 UNIQUE + JETSON 디바이스 시드
--               (S15P11E205-107, S15P11E205-143)
--
-- 🔴 순차 정수(V4)가 아니라 타임스탬프 버전이다. 되돌리지 마라.
--
--    2026-07-30, 순차 정수 방식으로 두 번째 번호 충돌이 났다. V4 를 AI 용으로 예약한 사실이
--    관제탑과 해당 세션에만 있었고 어종 시드 브랜치는 알 방법이 없어 같은 V4 를 푸시했다.
--    예약을 공유할 방법이 없다는 것이 순차 정수 방식의 구조적 실패 지점이다.
--
--    Flyway 는 버전을 "숫자 배열" 로 비교한다. V4 는 [4], V20260730_1 은 [20260730, 1] 이라
--    우리 것이 항상 뒤에 온다(형식 혼용도 허용된다). 생성 시각이 고유하므로 번호 충돌이
--    구조적으로 불가능해지고 예약·협상 자체가 필요 없어진다.
--
-- ⚠️ Flyway 는 append-only 다. 이 파일이 한 번이라도 적용되면 수정할 수 없다(checksum).
--    로컬에서 이미 돌렸다면 고치는 대신 DB 를 지우고 다시 올려라.
--
-- ⚠️ MySQL 의 DDL 은 각 문장이 암묵적 커밋이다. 파일 중간에서 실패하면 앞 문장은 남고
--    Flyway 는 이 버전을 failed 로 기록해 앱 부팅을 막는다(flyway:repair 필요).
--    그래서 같은 테이블에 대한 변경은 되도록 한 문장으로 묶었다.
-- =====================================================================


-- ---------------------------------------------------------------------
-- 1. vision_result — 이상행동 컬럼 DROP + UNIQUE 교체 (S15P11E205-107)
--
-- 배경: 2026-07-30 사용자 결정. AI 는 abnormalBehavior 를 실제로 발행하지만
--   백엔드는 저장하지 않는다. 판단 기준(무엇이 '이상'인가)이 정해지지 않았고,
--   behavior_note 는 발행조차 되지 않아 영원히 NULL 인 컬럼이었다.
--
-- UNIQUE 를 넣는 이유: vision_result 에는 제약이 없어 같은 detected_at 이 두 번 오면
--   그대로 2행이 쌓인다. MQTT QoS 1 은 at-least-once 라 브로커가 PUBACK 을 제때 못 받으면
--   같은 메시지를 재전송한다 — 실제로 오는 중복이다(sensor_reading 의 uq_reading 과 같은 이유).
--
-- idx_vision_tank_time 을 지우는 이유: uq_vision 과 컬럼·순서가 (tank_id, detected_at) 으로
--   완전히 같아 100% 중복이다. 5초 주기로 하루 17,280행이 들어오는 테이블에서
--   같은 인덱스를 두 벌 유지하면 쓰기 비용만 두 배가 된다.
--   fk_vision_tank 가 tank_id 인덱스를 요구하지만 uq_vision 의 선두 컬럼이 tank_id 라 충족된다.
--
-- 한 문장으로 묶었다 — ADD 와 DROP 을 나누면 그 사이에 실패했을 때
-- "인덱스가 둘 다 있는" 어중간한 상태로 남는다.
-- ---------------------------------------------------------------------
ALTER TABLE vision_result
  DROP COLUMN abnormal_behavior,
  DROP COLUMN behavior_note,
  ADD UNIQUE KEY uq_vision (tank_id, detected_at),
  DROP INDEX idx_vision_tank_time;


-- ---------------------------------------------------------------------
-- 2. alert.alert_type 에서 BEHAVIOR 제거 (S15P11E205-107)
--
-- BEHAVIOR 경보의 트리거 소스가 vision_result.abnormal_behavior 였다. 그 컬럼이 사라졌으니
-- 이 값은 영원히 만들어질 수 없다. 남겨두면 "왜 BEHAVIOR 경보가 안 오지" 를 누군가 언젠가 묻는다.
--
-- ⚠️ ENUM 값 제거는 테이블 재작성이고, 그 값을 쓰는 행이 하나라도 있으면 실패한다.
--    현재 alert 은 0행이라 안전하다. 나중에 행이 쌓인 뒤에는 이 문장을 그대로 쓸 수 없다.
--
-- ⚠️ 남은 4값의 순서를 바꾸지 마라. ENUM 은 내부적으로 정수로 저장돼 순서가 곧 값이다.
--    제거는 목록 끝(BEHAVIOR)에서만 일어나므로 앞 4개의 정수값은 그대로 유지된다.
--
-- ⚠️ AlertType Java enum 은 아직 존재하지 않는다(2026-07-30 확인 — alert 도메인 미구현).
--    알림 담당이 만들 때 BEHAVIOR 를 넣으면 ddl-auto:validate 가 부팅에서 막는다.
-- ---------------------------------------------------------------------
ALTER TABLE alert
  MODIFY COLUMN alert_type
  ENUM('WATER_QUALITY','LEAK','SENSOR','DEVICE') NOT NULL;


-- ---------------------------------------------------------------------
-- 3. JETSON 디바이스 시드 (S15P11E205-143)
--
-- heartbeat 수신은 device.last_seen_at 을 UPDATE 한다. 갱신할 행이 없으면 조용히 0행 매칭으로
-- 끝나므로, 행이 없다는 사실 자체가 증상 없는 실패가 된다.
--
-- api_key_hash='N/A' 는 어떤 해시 검증과도 일치하지 않는다 — 자리표시자다.
-- 디바이스 API 키 인증(/api/v1/ingest/**)은 별도 과제이며 그때 실제 해시로 교체한다.
--
-- 멱등하게 쓴다. EC2 는 이미 돌고 있어 행이 있을 수 있고, 있는데 실패하면
-- Flyway 가 failed 로 기록해 앱 부팅 자체가 막힌다.
--
-- V2 의 ON DUPLICATE KEY UPDATE <pk>=<pk> 관용구를 쓰지 않았다. 그건 PK 를 명시해야 성립하는데
-- (device_id=1), device 에는 (tank_id, device_type) UNIQUE 가 없어서 누가 먼저 device_id=1 을
-- RPI5 로 채워 두면 이 INSERT 가 "이미 있음" 으로 조용히 넘어가고 JETSON 행은 끝내 생기지 않는다.
-- 실제 의미상의 키로 검사하는 NOT EXISTS 가 그 함정을 피한다. device_id 는 AUTO_INCREMENT 에 맡긴다.
-- ---------------------------------------------------------------------
INSERT INTO device (tank_id, device_type, api_key_hash, status, created_at)
SELECT 1, 'JETSON', 'N/A', 'ACTIVE', NOW(3)
  FROM DUAL
 WHERE NOT EXISTS (
   SELECT 1 FROM device WHERE tank_id = 1 AND device_type = 'JETSON'
 );
