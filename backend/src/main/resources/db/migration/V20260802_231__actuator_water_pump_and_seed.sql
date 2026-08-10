-- =============================================================================
-- S15P11E205-231 액추에이터 실제 상태
--
-- 하는 일 세 가지
--   ① type ENUM 에 WATER_PUMP 추가
--   ② (tank_id, type) 유니크 키 추가
--   ③ tank 1 의 액추에이터 5행 시드(전부 UNKNOWN)
--
-- 파일명 규칙 — V<날짜>_<티켓번호>__<설명>. 순번(_1, _2)을 쓰지 않는 이유는
-- 여덟 세션이 동시에 도는데 서로 무엇을 집었는지 알 방법이 없어서다.
-- 티켓 번호는 전역 유일하므로 충돌이 구조적으로 불가능하다.
--
-- Flyway out-of-order 가 켜져 있어 번호 순서는 위험이 아니다.
-- 유일한 실질 위험은 "같은 테이블을 두 브랜치가 동시에 ALTER" 인데,
-- 2026-08-02 워크트리 8개 전수 조사 결과 actuator 를 건드리는 브랜치가 0건이었다.
-- =============================================================================

-- ① WATER_PUMP 추가 ----------------------------------------------------------
--
-- 왜 필요한가 — 하드웨어가 실제로 물펌프 상태를 발행한다.
--   auto_control_runtime.py:126-144  → smartfishtank/e205/device/water-pump
--   device_controller.py:23          → DEVICES = ("cooler", "air", "waterPump")
--
-- ERD 정합 문서는 REFILL_PUMP 를 "보충펌프 BE 미추적=엣지 자율제어" 라는 이유로 뺐지만,
-- 그 결정에는 "[열린 충돌] FE-002/FE-010 과 정합 필요" 딱지가 붙어 있었다.
-- 이제 HW 가 상태를 쏜다는 증거가 생겼고, MqttTopics.commandWaterDevice()
-- (smartfishtank/e205/commands/device/water) 도 이미 계약에 있다 —
-- 즉 "물펌프를 제어하는 토픽은 있는데 그 장치를 가리킬 ENUM 값이 없는" 모순 상태였다.
--
-- ⚠️ ENUM 값은 끝에 붙이지 말고 의미 순서(냉난방 → 순환 → 급여)에 맞춰 넣는다.
--    MySQL ENUM 의 내부 정수는 선언 순서로 정해지지만 우리는 EnumType.STRING 으로
--    읽고 쓰므로 순서가 데이터에 영향을 주지 않는다. 가독성만 얻고 잃는 것이 없다.
ALTER TABLE actuator
  MODIFY type ENUM('HEATER','COOLING_FAN','AIR_PUMP','WATER_PUMP','FEEDER') NOT NULL;

-- ② (tank_id, type) 유니크 --------------------------------------------------
--
-- V1 에는 KEY idx_actuator_tank (tank_id) 하나뿐이라 같은 어항에 같은 타입이
-- 여러 행 생길 수 있었다. 상태 수신은 "어항+타입으로 한 행을 찾아 갱신" 이므로
-- 중복 행이 생기면 어느 것을 읽을지 비결정적이 된다.
--
-- 유니크가 생기면 idx_actuator_tank 는 이 인덱스의 앞자리(tank_id)로 대체되지만,
-- DROP 하지 않는다 — 다른 브랜치가 그 이름을 참조할 수 있고 이득이 미미하다.
ALTER TABLE actuator
  ADD UNIQUE KEY uq_actuator_tank_type (tank_id, type);

-- ③ tank 1 시드 --------------------------------------------------------------
--
-- 시드가 없으면 GET /tanks/1/actuators 가 빈 배열을 낸다.
-- 하드코딩을 지운 자리에 빈 화면이 남는 것은 지금보다 나쁘다.
--
-- 전부 UNKNOWN 으로 시작한다. ON/OFF 를 지어내지 않는다 —
-- 아직 아무 메시지도 받지 않았다는 것이 사실이고, ENUM 에 그 사실을 담을 값이 있다.
--
-- name 은 NOT NULL 이라 채워야 한다. FE 는 자기 라벨을 쓰므로 여기 값은 운영/로그용이다.
--
-- ON DUPLICATE KEY UPDATE 관용구는 V2 의 tank 시드와 같다.
-- 재실행해도 기존 상태를 덮지 않는다 — actuator_id = actuator_id 는 아무것도 바꾸지 않는
-- no-op 이고, 이미 받아 둔 current_state 를 UNKNOWN 으로 되돌리면 안 되기 때문이다.
INSERT INTO actuator (tank_id, type, name, current_state, created_at, updated_at)
VALUES
  (1, 'HEATER',      '히터',    'UNKNOWN', NOW(3), NOW(3)),
  (1, 'COOLING_FAN', '냉각팬',  'UNKNOWN', NOW(3), NOW(3)),
  (1, 'AIR_PUMP',    '에어펌프', 'UNKNOWN', NOW(3), NOW(3)),
  (1, 'WATER_PUMP',  '물펌프',  'UNKNOWN', NOW(3), NOW(3)),
  (1, 'FEEDER',      '급여기',  'UNKNOWN', NOW(3), NOW(3))
ON DUPLICATE KEY UPDATE actuator_id = actuator_id;
