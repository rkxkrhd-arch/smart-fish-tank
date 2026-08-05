-- =====================================================================
-- V20260808_271 — 염도 3등급을 tank_setting 에 선계산해 저장 (S15P11E205-271)
--
-- 지금까지 염도는 telemetry 를 받을 때마다 그 자리에서 계산했다.
--   TelemetryMapper.addSalinity → SalinityCalculator.estimatePpt(baseline, state)
--
-- 이 마이그레이션 이후로는 기준 염도를 저장하는 순간 세 값을 함께 굳혀 두고,
-- telemetry 는 수위 등급으로 셋 중 하나를 고르기만 한다.
--
--   salinity_normal   수위 NORMAL  (두 접점 모두 잠김)
--   salinity_caution  수위 CAUTION (위 접점만 노출)
--   salinity_danger   수위 DANGER  (아래 접점도 노출 · 센서 고장 조합 포함)
--
-- 단위는 ppt 다. baseline_salinity 와 같다 — SG 로 섞으면 판정이 무증상으로 망가진다
-- (V20260804_248 의 근거와 동일).
-- =====================================================================


-- ---------------------------------------------------------------------
-- 계산식 — 증발 보존
--
--   물만 증발하고 소금은 남는다.  S0 × V0 = S1 × V1
--   단면적이 균일하면 V = A × h 라 A 가 소거된다.
--
--       S1 = S0 × h0 / h1
--
-- 높이는 접점 두 개의 물리적 위치에서 온다 (WaterLevelGeometry).
--
--       LOWER_CONTACT_CM   = 12.0    아래 접점 (GP9 · tankAbnormal)
--       UPPER_CONTACT_CM   = 16.5    위 접점  (GP8 · tankNormal)
--       BASELINE_LEVEL_CM  = 16.5    기준 수위 = 위 접점
--
--   NORMAL   h1 = 16.50   → × 16.5/16.50 = 1.0000
--   CAUTION  h1 = 14.25   → × 16.5/14.25 = 1.1579   (두 접점의 중점)
--   DANGER   h1 = 12.00   → × 16.5/12.00 = 1.3750
--
--   기준 30.5600 ppt → 30.5600 · 35.3853 · 42.0200
--
-- 🔴 이 세 높이는 HW 실측 대기 중인 임시값이다.
--    실측이 오면 WaterLevelGeometry 의 세 상수를 바꾸고 **이 세 컬럼을 다시 백필해야 한다.**
--    아래 UPDATE 문을 그대로 다시 실행하면 된다(새 배수로 숫자만 바꿔서).
--
-- 🔴 높이 상수가 여기(SQL)와 WaterLevelGeometry(Java) 두 곳에 있다.
--    파생값을 컬럼으로 굳히기로 한 이상 피할 수 없는 중복이다(사용자 결정 2026-08-05).
--    앱이 쓰는 정본은 Java 쪽이고, 이 SQL 은 **기존 행을 한 번 메우는 용도**다.
--    앞으로 생기거나 바뀌는 값은 TankBaselineRepository.upsertBaselineFromSg 가 쓴다.
-- ---------------------------------------------------------------------
ALTER TABLE tank_setting
  ADD COLUMN salinity_normal  DECIMAL(10,4) NULL AFTER baseline_at,
  ADD COLUMN salinity_caution DECIMAL(10,4) NULL AFTER salinity_normal,
  ADD COLUMN salinity_danger  DECIMAL(10,4) NULL AFTER salinity_caution;


-- ---------------------------------------------------------------------
-- 기존 행 백필
--
-- baseline_salinity 가 NULL 인 행은 그대로 둔다 — 기준값이 없으면 파생값도 없다.
-- 0 이나 기본값으로 채우면 그 숫자가 판정을 타고 푸시까지 나간다
-- (TankBaselineRepository.findBaselineSalinityPpt 가 같은 이유로 NULL 을 걸러낸다).
--
-- ROUND(..., 4) 는 컬럼이 DECIMAL(10,4) 라서다. sensor_reading.value 와 같은 자리수이고,
-- SalinityCalculator.SCALE 도 4 다 — 세 곳이 같은 값이어야 앱이 계산한 값과
-- DB 에 굳혀 둔 값이 마지막 자리까지 일치한다.
-- ---------------------------------------------------------------------
UPDATE tank_setting
   SET salinity_normal  = ROUND(baseline_salinity * 16.5 / 16.50, 4),
       salinity_caution = ROUND(baseline_salinity * 16.5 / 14.25, 4),
       salinity_danger  = ROUND(baseline_salinity * 16.5 / 12.00, 4),
       updated_at       = UTC_TIMESTAMP(3)
 WHERE baseline_salinity IS NOT NULL;
