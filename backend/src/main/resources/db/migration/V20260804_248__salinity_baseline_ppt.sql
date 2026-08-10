-- =====================================================================
-- V20260804_248 — baseline_salinity 를 SG 에서 ppt 로 통일하고 tank 1 기준값을 채운다
--                 (S15P11E205-248)
--
-- 무엇을
--   1) 기존 행의 baseline_salinity 를 SG → ppt 로 환산한다
--   2) tank 1(센서 어항)에 기준값을 넣는다
--
-- 왜
--   S15P11E205-232 가 염분 산출 계층(SalinityCalculator)을 완성했는데
--   프로덕션에서 SALINITY 행이 0건이었다. EC2 실측:
--
--     sensor_reading   TEMPERATURE 1995 · WATER_LEVEL 1960 · PH 17 · AMMONIA 21
--                      SALINITY 0          ← 아예 없음
--     tank_setting     tank 1     baseline_salinity NULL   ← 센서가 여기로 들어온다
--                      tank 2~10  baseline_salinity 1.0230 ← 온보딩이 여기에 쓴다
--
--   온보딩은 myTankId(2~10)에 쓰고 센서값은 tank_id=1 로 들어온다
--   (TelemetryService.DEMO_TANK_ID). tank 1 에 기준값이 없으니 산출이 매번 건너뛰어졌다.
--   어종에서 똑같은 사고가 났고 V20260801_1 이 tank 1 시드로 해결했다. 같은 처방이다.
--
-- 🔴 단위를 ppt 로 정한 근거
--   ① 옆 컬럼 target_salinity_min/max 가 ppt 다 (V1__init.sql:210-211)
--   ② 판정 구간이 marine_species.salinity_min/max(26.60~33.20 ppt)에서 온다.
--      SG(1.023)를 재면 ThresholdBand.classify 가 영원히 CRITICAL 을 돌려준다 — 무증상이다
--   ③ 증발 보존식 S1 = S0 × h0/h1 은 ppt 에서만 선형이다.
--      SG 는 1+k·ppt 라 비율을 곱하면 1.023 × 14/12 = 1.1935 같은 불가능한 값이 나온다
--   ④ 푸시 문장이 SensorType.SALINITY 의 scale=1 로 자리수를 고정한다.
--      SG 를 넣으면 1.023 이 "1.0" 으로 반올림돼 값이 문장에서 사라진다
--
--   SG 는 입력(온보딩)과 표시(FE)에서만 쓴다. 변환은 경계 두 곳에서만 한다.
--
-- 🔴 환산 상수의 정본은 SalinityUnits 다 — 여기 숫자는 사본이다
--   앵커: V3__seed_marine_species.sql:14 "25C 기준: SG 1.020 = 26.60 ppt, 1.025 = 33.20 ppt"
--   기울기 = (33.20 - 26.60) / (1.025 - 1.020) = 1320 ppt/SG
--
--   ⚠️ SalinityUnits 의 앵커를 고치면 이 파일은 따라가지 않는다.
--      이미 흘러간 마이그레이션은 되돌릴 수 없으므로, 그때는 새 마이그레이션으로
--      기존 행을 다시 환산해야 한다.
--
-- 🔴 멱등 가드 — WHERE baseline_salinity < 2
--   SG 는 1.0~1.1 이고 ppt 는 20~40 이라 값 자체로 구분된다.
--   가드가 없으면 재실행 시 30.56 → 26.60 + 29.54×1320 = 약 39,000 이 된다.
--   Flyway 는 같은 버전을 두 번 돌리지 않지만, 로컬에서 clean 후 부분 복원 같은
--   상황에서 사람이 손으로 돌릴 수 있다. 그때 조용히 망가지지 않게 한다.
-- =====================================================================

-- ---------------------------------------------------------------------
-- 1. 기존 행 SG → ppt
-- ---------------------------------------------------------------------
UPDATE tank_setting
   SET baseline_salinity = 26.60 + (baseline_salinity - 1.020) * 1320,
       updated_at        = UTC_TIMESTAMP(3)
 WHERE baseline_salinity IS NOT NULL
   AND baseline_salinity < 2;

-- ---------------------------------------------------------------------
-- 2. tank 1(센서 어항) 기준값
--
--    값의 출처 — 온보딩 기본값 SG 1.023 (mobile/constants/onboarding-defaults.ts)
--    = 26.60 + (1.023 - 1.020) × 1320 = 30.5600 ppt
--
--    tank 1 은 사용자가 온보딩을 거치지 않는 데모 어항이라 기준값을 넣을 경로가 없다.
--    실제 수조의 염도를 재서 넣는 것이 정확하지만, 지금은 다른 어항과 같은 값으로 둔다.
--    실측이 생기면 UPDATE 한 줄로 바꿀 수 있다.
--
--    ⚠️ INSERT 가 아니라 UPDATE 다 — tank 1 행은 이미 있다(전 컬럼 NULL).
--       그래도 없을 수 있는 환경(로컬 clean 직후)을 위해 ON DUPLICATE 형태로 쓴다.
--       tank_setting.tank_id 는 tank(tank_id) 를 참조하는 FK 라, tank 1 이 없는 환경에서는
--       이 문장이 ERROR 1452 로 실패한다. V2 가 tank 1 을 시드하므로 순서상 문제없다.
-- ---------------------------------------------------------------------
INSERT INTO tank_setting (tank_id, baseline_salinity, baseline_at, updated_at)
VALUES (1, 30.5600, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3))
ON DUPLICATE KEY UPDATE
    baseline_salinity = VALUES(baseline_salinity),
    baseline_at       = VALUES(baseline_at),
    updated_at        = VALUES(updated_at);
