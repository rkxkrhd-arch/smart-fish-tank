-- =====================================================================
-- V20260807_245 — 자동제어 네 축의 컬럼 기본값을 ON 으로 바꾸고
--                 기존 행(tank 1 시드 포함)을 백필한다 (S15P11E205-245)
--
-- 무엇을
--   ① auto_control_temperature · auto_control_ph_ammonia
--      auto_control_water_level · auto_control_feed   SET DEFAULT 1
--   ② 기존 전 행을 네 축 모두 1 로 UPDATE
--
-- 🔴 EC2 에는 2026-08-05 에 사람이 손으로 이미 적용했다. 이 파일은 그것을 재현해
--    repo 가 갈라지지 않게 하는 것이 목적이다. 이 파일이 없으면 새 DB
--    (팀원 로컬 · 평가 환경 · 재구축)만 DEFAULT 0 으로 만들어진다.
--    SET DEFAULT 도 상수 UPDATE 도 멱등이라 EC2 에서 다시 돌아도 안전하다.
--
-- 왜 기본값을 뒤집는가 — 펌웨어가 먼저 뒤집혔다
--   smartFishTank_HW/control_config.py:47  (develop 27e95be)
--     # Hardware integration default: every supported policy is enabled.
--     DEFAULT_AUTO_CONTROL = {"temperature": True, "ph": True, "ammonia": True,
--                             "waterLevel": True, "feeder": True}
--
--   V20260803_229 가 이 컬럼들을 DEFAULT FALSE 로 만든 근거가 바로 그때의
--   DEFAULT_AUTO_CONTROL 이 넷 다 False("Safe first boot") 였다는 것이다.
--   그 근거가 사라졌다. 지금 DEFAULT 0 을 유지하면 화면은 "자동제어 꺼짐" 인데
--   기기는 자기 기본값으로 전부 제어하는 상태가 된다 — 두 층이 반대를 말한다.
--   DB · 펌웨어 · 폴백(AutoControlSettings.allOn) 세 곳을 같은 규칙으로 맞춘다.
--
-- 🔴 파일명의 날짜가 20260805(티켓 번호와 짝이 맞는 날)가 아닌 이유
--   application.yml 에 out-of-order: true 가 켜져 있어 번호 순서가 강제되지 않는다.
--   Flyway 는 버전을 숫자 배열로 비교하고 밑줄은 점으로 읽는다.
--
--     [20260805, 245] < [20260805, 249]     ← 249 가 auto_control_ph_ammonia 를 만든다
--     [20260805, 245] < [20260805, 252]     ← 252 가 auto_control_feed 로 개명한다
--
--   즉 20260805_245 로 두면 새 DB 에서 두 컬럼이 아직 없는 시점에 돌아
--   ERROR 1054(Unknown column) 로 죽는다. 20260806_245 도 20260806_253 ·
--   20260806_259 보다 앞이라 "날짜가 뒤면 뒤에 돈다" 는 규칙이 흐려진다.
--   그래서 날짜를 뒤로 민다 — V20260805_252 가 같은 함정을 같은 방법으로 피했다.
--
--   ⚠️ V20260804_248 보다도 뒤여야 한다. 그 파일이 tank 1 시드 행을 INSERT 하고,
--      ②의 백필이 그 행을 대상으로 삼는다.
-- =====================================================================


-- ---------------------------------------------------------------------
-- ① 컬럼 기본값 — 새 INSERT 에만 적용된다
--
-- 이 DEFAULT 가 죽은 설정이 아닌 이유 — 온보딩이 네 컬럼을 명시하지 않는다.
--   OnboardingRepository.insertTankSetting
--     INSERT INTO tank_setting (tank_id, baseline_salinity, baseline_at, updated_at)
--   명시했다면 DEFAULT 를 고쳐도 아무 일도 일어나지 않아 Java 를 고쳐야 했다.
--
-- 실측 증거 — 리셋 후 새로 온보딩한 tank 101 이 DEFAULT 0 시절에 0 0 0 0 으로 생겼다.
--
-- 🔴 BOOLEAN 은 TINYINT(1) 의 별칭이라 값 표기를 1 로 쓴다. EC2 에 손으로 넣은 문장과
--    글자까지 같게 두는 것이 목적이다 — SHOW CREATE TABLE 이 DEFAULT '1' 로 보인다.
--
-- MySQL 8.0.46 에서 ALTER COLUMN ... SET DEFAULT 는 메타데이터만 바꾼다.
-- 테이블 재작성도 락도 없다 — 그래서 네 축을 한 문장에 넣는 것이 비용 문제는 아니고,
-- 넷이 하나의 결정이라는 사실을 문장 모양으로 남기는 것이다.
-- ---------------------------------------------------------------------
ALTER TABLE tank_setting
  ALTER COLUMN auto_control_temperature SET DEFAULT 1,
  ALTER COLUMN auto_control_ph_ammonia  SET DEFAULT 1,
  ALTER COLUMN auto_control_water_level SET DEFAULT 1,
  ALTER COLUMN auto_control_feed        SET DEFAULT 1;


-- ---------------------------------------------------------------------
-- ② 기존 행 백필 — 없으면 tank 1 이 영원히 0 이다
--
-- DEFAULT 는 새 INSERT 에만 적용된다. 그리고 새 DB 에서 순서가 이렇게 된다.
--
--   V20260804_248   INSERT INTO tank_setting ... (tank 1 시드)
--                   ↑ auto_control_* 를 명시하지 않으므로 그때의 DEFAULT(0) 이 박힌다
--   이 파일          ALTER ... SET DEFAULT 1
--
-- 날짜가 뒤라서(그래야 ①이 성립한다) tank 1 시드 행은 여전히 0 0 0 0 이 된다.
-- tank 1 은 사용자가 온보딩을 거치지 않는 센서 어항이라 값을 고칠 경로가 아예 없다.
-- 그래서 UPDATE 가 필요하다 — 티켓 제목의 "tank 1 시드 정합" 이 이것이다.
--
-- ⚠️ WHERE 가 없는 것은 의도다 — 배포 시점에 사용자가 일부러 끈 축이 다시 켜진다.
--    마이그레이션은 DB 당 한 번이라 1회성이고, EC2 는 이미 전 행이 1 이라 실질 변화가 없다.
--    (조용히 넘기지 않기 위해 여기 적는다. 커밋 메시지·MR 에도 같은 문장이 있다.)
--    "0 인 행만 켠다" 같은 가드는 의미가 없다 — 켤 대상이 정확히 그 행들이다.
--
-- ⚠️ updated_at 은 건드리지 않는다. V20260805_249 의 ph·암모니아 백필과 같은 원칙이다.
--    이 UPDATE 는 사용자의 설정 변경이 아니라 스키마 기본값과의 정합이다.
--    updated_at 을 움직이면 EC2 처럼 값이 하나도 바뀌지 않는 환경에도
--    "누군가 방금 설정을 바꿨다" 는 거짓 흔적이 남는다.
--
-- 상수 대입이라 몇 번 돌려도 결과가 같다 — 사람이 손으로 다시 돌려도 안전하다.
-- ---------------------------------------------------------------------
UPDATE tank_setting
   SET auto_control_temperature = 1,
       auto_control_ph_ammonia  = 1,
       auto_control_water_level = 1,
       auto_control_feed        = 1;
