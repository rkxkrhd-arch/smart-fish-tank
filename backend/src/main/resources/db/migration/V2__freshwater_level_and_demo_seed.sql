-- =====================================================================
-- V2 — FRESHWATER_LEVEL 센서 타입 추가 + e205 데모 시드 (S15P11E205-97)
--
-- 배경: HW telemetry 계약 확정(2026-07-29)으로 담수 보충통 수위가 들어온다.
--   {"waterLevel": {"tankNormal":.., "tankAbnormal":.., "freshwaterAvailable":..}}
--   앞의 둘은 같은 어항 수위를 두 소자가 보는 것이라 WATER_LEVEL 한 행으로 합치지만,
--   freshwaterAvailable 은 어항이 아니라 보충통이라 물리적으로 별개다 → 새 타입.
--
-- ⚠️ Flyway 는 append-only 다. 이 파일이 한 번 적용되면 수정할 수 없다(checksum).
-- =====================================================================

-- ---------------------------------------------------------------------
-- 1. sensor_type ENUM 확장 — 5개 테이블 전부
--
-- 같은 ENUM 정의가 5곳에 복제돼 있다. 하나라도 빠뜨리면 ddl-auto:validate 가
-- 부팅을 막는다. 특히 alert 를 잊기 쉽다(테이블 이름에 sensor 가 없어서).
--
-- 새 값은 반드시 목록 "끝"에 붙인다. 중간에 끼워넣으면 기존 행의 내부 정수값이
-- 전부 밀려 데이터가 조용히 뒤바뀐다.
--
-- SALINITY 는 계약상 안 쓰기로 했지만 V1 에 있으므로 그대로 둔다.
-- ENUM 에서 값을 빼는 건 테이블 재작성이고, 그 값을 쓰는 행이 하나라도 있으면 실패한다.
-- ---------------------------------------------------------------------

-- sensor_reading 은 RANGE 파티션 테이블이라 MODIFY 가 전체 재구축이다.
-- 지금은 행이 0건이라 순식간에 끝난다. 데이터가 쌓인 뒤엔 훨씬 비싸다.
ALTER TABLE sensor_reading
  MODIFY COLUMN sensor_type
  ENUM('TEMPERATURE','PH','AMMONIA','WATER_LEVEL','SALINITY','FRESHWATER_LEVEL') NOT NULL;

ALTER TABLE sensor_reading_1m
  MODIFY COLUMN sensor_type
  ENUM('TEMPERATURE','PH','AMMONIA','WATER_LEVEL','SALINITY','FRESHWATER_LEVEL') NOT NULL;

ALTER TABLE sensor_reading_1h
  MODIFY COLUMN sensor_type
  ENUM('TEMPERATURE','PH','AMMONIA','WATER_LEVEL','SALINITY','FRESHWATER_LEVEL') NOT NULL;

ALTER TABLE sensor_reading_1d
  MODIFY COLUMN sensor_type
  ENUM('TEMPERATURE','PH','AMMONIA','WATER_LEVEL','SALINITY','FRESHWATER_LEVEL') NOT NULL;

-- ⚠️ alert.sensor_type 만 NULL 허용이다(센서와 무관한 경보가 있으므로).
--    여기에 NOT NULL 을 붙이면 계약이 바뀐다. 붙이지 말 것.
ALTER TABLE alert
  MODIFY COLUMN sensor_type
  ENUM('TEMPERATURE','PH','AMMONIA','WATER_LEVEL','SALINITY','FRESHWATER_LEVEL');


-- ---------------------------------------------------------------------
-- 2. e205 데모 시드 — user / tank / tank_member
--
-- 로그인 기능이 후순위로 밀린 상태에서 telemetry 수신을 시연해야 한다.
-- sensor_reading 자체는 파티션 테이블이라 FK 가 없어서 tank 없이도 들어가지만,
-- alert 에는 fk_alert_tank 가 걸려 있다. 센서 고장 경보(alert_type='SENSOR')를
-- 올리는 순간 tank 행이 없으면 FK 위반으로 실패한다.
--
-- 멱등하게 쓴다. EC2 는 2026-07-28 부터 V1 로 돌고 있어 이미 행이 있을 수 있고,
-- 그 경우 이 마이그레이션이 실패하면 Flyway 가 실패로 기록해 앱 부팅 자체를 막는다.
-- ON DUPLICATE KEY UPDATE <pk>=<pk> 는 "이미 있으면 아무것도 하지 않는다"는 관용구다.
-- ---------------------------------------------------------------------

-- password_hash='N/A' 는 어떤 bcrypt 검증과도 일치하지 않는다 → 이 계정으로는 로그인 불가.
-- 소유자 자리를 채우기 위한 자리표시자일 뿐 실제 사용자가 아니다.
INSERT INTO `user` (user_id, email, password_hash, nickname, status, created_at, updated_at)
VALUES (1, 'demo@e205.local', 'N/A', '데모', 'ACTIVE', NOW(3), NOW(3))
ON DUPLICATE KEY UPDATE user_id = user_id;

-- tank_id = 1 은 코드에서 상수로 참조한다(telemetry payload 에 어항 식별자가 없다).
-- 토픽이 smartfishtank/e205/... 로 고정이라 어항이 하나뿐인 지금은 이 매핑이 성립한다.
INSERT INTO tank (tank_id, owner_id, name, created_at, updated_at)
VALUES (1, 1, 'e205 어항', NOW(3), NOW(3))
ON DUPLICATE KEY UPDATE tank_id = tank_id;

-- uq_member (tank_id, user_id) 가 있어 중복 삽입은 이 관용구로 막힌다.
INSERT INTO tank_member (tank_id, user_id, created_at)
VALUES (1, 1, NOW(3))
ON DUPLICATE KEY UPDATE tank_id = tank_id;
