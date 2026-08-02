-- =====================================================================
-- V20260803_229 — tank_setting 자동제어를 센서별 4개 컬럼으로 분리 (S15P11E205-229)
--
-- 파일명 규칙(2026-08-02 확정) — V<날짜>_<티켓번호>__<설명>.
-- 순번(_1, _2)은 여덟 세션이 동시에 도는 상황에서 서로 무엇을 썼는지 알 방법이 없어
-- 반드시 충돌한다. 티켓 번호는 세상에 하나뿐이라 겹치지 않는다.
--
-- JSON 컬럼이 아니라 컬럼 분리인 이유 — 키가 하드웨어 펌웨어에 고정돼 있어 늘어나지 않는다.
-- smartFishTank_HW/control_config.py 의 CONTROL_KEYS 가 정본이고, 그 파일은 모르는 키가
-- 오면 ValueError 를 던진다. 즉 "나중에 키가 추가될 것" 이라는 JSON 의 유일한 장점이
-- 이 데이터에는 성립하지 않는다. 대신 컬럼이면 인덱스·NOT NULL·기본값을 DB 가 지킨다.
--
-- ⚠️ 컬럼명은 JSON 키와 1:1 로 대응한다. 이름을 바꾸지 마라.
--      temperature → auto_control_temperature
--      ph          → auto_control_ph
--      ammonia     → auto_control_ammonia
--      waterLevel  → auto_control_water_level
-- =====================================================================


-- ---------------------------------------------------------------------
-- 1. 센서별 자동제어 ON/OFF 4개 컬럼
--
-- 기본값이 FALSE 인 이유 — control_config.py 의 DEFAULT_AUTO_CONTROL 이 넷 다 False 이고
-- 주석이 "Safe first boot: sensing continues, but no actuator runs until a retained
-- backend configuration is received" 라고 밝힌다. 즉 하드웨어의 규칙은
-- "설정한 적 없음 = 꺼짐" 이다. 백엔드가 TRUE 로 시작하면 두 층의 기본값이 어긋난다.
--
-- 백필하지 않는 이유는 아래 2번 참조.
-- ---------------------------------------------------------------------
ALTER TABLE tank_setting
  ADD COLUMN auto_control_temperature BOOLEAN NOT NULL DEFAULT FALSE AFTER auto_control_enabled,
  ADD COLUMN auto_control_ph          BOOLEAN NOT NULL DEFAULT FALSE AFTER auto_control_temperature,
  ADD COLUMN auto_control_ammonia     BOOLEAN NOT NULL DEFAULT FALSE AFTER auto_control_ph,
  ADD COLUMN auto_control_water_level BOOLEAN NOT NULL DEFAULT FALSE AFTER auto_control_ammonia;


-- ---------------------------------------------------------------------
-- 2. auto_control_enabled 는 폐기하되 이번에는 지우지 않는다
--
-- ⛔ 이 컬럼을 새로 읽거나 쓰지 마라. 위 4개 컬럼이 정본이다.
--
-- 백필을 하지 않는 이유 — 보존할 데이터가 없다. 이 컬럼을 읽거나 쓴 Java 코드가
-- 지금까지 0건이라(V1__init.sql:215 한 곳에만 존재) 들어 있는 TRUE 는 사용자의 의사가
-- 아니라 V1 의 DEFAULT TRUE 다. 그대로 옮기면 아무도 켠 적 없는 자동제어 4종이
-- 켜진 것처럼 보인다.
--
-- FALSE 로 통일하면 세 지점의 규칙이 하나가 된다:
--   ① 새 컬럼 기본값  ② 기존 행의 값  ③ tank_setting 행이 아예 없을 때 GET 이 주는 값
-- 전부 "설정한 적 없음 = 꺼짐" 이고, 이건 하드웨어의 Safe first boot 과 같은 규칙이다.
--
-- 지금 DROP 하지 않는 이유 — Flyway 규칙 ②("더하기를 먼저 흘려보낸다", application.yml).
-- 참조가 0건이라 규칙 ③("빼기는 develop 참조 0건 확인 후")은 통과하지만,
-- 형제 브랜치(-189/-190/-195/-228)가 마이그레이션을 아직 커밋하지 않아 그쪽이 이 컬럼을
-- 쓸지 알 수 없다. ADD 는 되돌릴 수 있고 DROP 은 되돌릴 수 없다.
-- 네 MR 이 모두 머지된 뒤 후속 티켓에서 DROP 한다.
-- ---------------------------------------------------------------------
