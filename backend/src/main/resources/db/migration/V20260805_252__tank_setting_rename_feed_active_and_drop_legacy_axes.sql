-- =====================================================================
-- V20260805_252 — feed_active 를 auto_control_feed 로 통일하고
--                 옛 pH·암모니아 축 컬럼 2개를 제거한다 (S15P11E205-252)
--
-- 무엇을
--   ① feed_active              → auto_control_feed   RENAME
--   ② auto_control_ph          DROP
--      auto_control_ammonia    DROP
--
-- 🔴 파일명의 날짜가 20260804(오늘)가 아닌 이유
--   application.yml 에 out-of-order: true 가 켜져 있어 번호 순서가 강제되지 않는다.
--   20260804.252 로 두면 새 DB 에서 20260805.249 보다 **먼저** 돌고, 그때는
--   feed_active 컬럼이 아직 없어서 ① 이 ERROR 1054 로 실패한다.
--   날짜 부분은 정렬 키다 — 직전 마이그레이션과 같은 날짜에 티켓 번호로 뒤에 붙인다.
-- =====================================================================


-- ---------------------------------------------------------------------
-- ① feed_active → auto_control_feed
--
-- 왜 이름을 바꾸나 — 대시보드가 장치 네 칸(냉각기·에어펌프·워터펌프·급여기)을
-- "자동제어가 걸려 있나" 하나의 기준으로 보여준다. 그런데 세 칸은
-- auto_control_* 에서 오고 급여기만 feed_active 에서 왔다. 같은 뜻의 값이
-- 이름만 다르면 읽는 쪽에 매핑이 하나 더 생기고, 그 매핑은 한쪽만 고쳐진다.
--
--   auto_control_temperature   냉각기
--   auto_control_ph_ammonia    에어펌프
--   auto_control_water_level   워터펌프
--   auto_control_feed          급여기      ← 이 줄을 맞추는 것이 목적이다
--
-- 🔴 CHANGE 가 아니라 RENAME COLUMN 을 쓴다.
--    CHANGE 는 타입을 다시 적어야 하고, 적은 타입이 원본과 한 글자라도 다르면
--    (BOOLEAN 은 TINYINT(1) 의 별칭이다) 조용히 타입 변경까지 함께 일어난다.
--    RENAME COLUMN 은 이름만 바꿔서 NOT NULL·DEFAULT·주석이 전부 보존된다.
--    MySQL 8.0 이상에서 쓸 수 있고, 이 프로젝트는 8.x 다.
--
-- ⚠️ 컬럼 주석은 RENAME 으로 보존되므로 COMMENT 를 다시 붙이지 않는다.
--    V20260805_249 는 이 컬럼에 COMMENT 를 달지 않았다 — 없는 것이 보존된다.
--
-- 🔴 이 변경은 되돌릴 수 없다. feed_active 는 **현재 배포된 앱이 읽고 쓰는**
--    컬럼이라, ADD 만 했던 V20260805_249 와 위험의 무게가 다르다.
--    새 jar 부팅이 실패해 옛 jar 를 되살리면 GET /tanks/{id}/feeding 과
--    예약 목록 발행이 즉시 ERROR 1054 로 깨진다.
--    단일 인스턴스 stop-start 배포라 롤링 중 두 버전이 겹치는 구간은 없고,
--    Java 변경(FeedingSettingRepository)이 같은 커밋에 함께 나간다.
--    2단계(ADD → 백필 → 양쪽 쓰기 → 후속 DROP)를 쓰지 않은 이유는
--    이름 통일이 목적인데 중간 단계가 두 이름을 동시에 살려 목적과 반대가 되기 때문이다.
-- ---------------------------------------------------------------------
ALTER TABLE tank_setting
  RENAME COLUMN feed_active TO auto_control_feed;


-- ---------------------------------------------------------------------
-- ② 옛 pH·암모니아 축 제거 — V20260805_249 가 예고한 2단계다
--
-- V20260805_249 가 두 컬럼을 auto_control_ph_ammonia 하나로 합치면서 OR 로 백필하고,
-- DROP 은 미뤘다. 그 주석의 원문:
--
--     🔴 옛 컬럼(auto_control_ph · auto_control_ammonia)을 지금 DROP 하지 않는다.
--        배포가 실패해 옛 앱이 되살아나면 없는 컬럼을 찾다 터진다.
--        이 MR 이 배포되어 안정화된 뒤 후속 티켓에서 DROP 한다.
--
-- 전제가 충족됐다 — EC2 flyway_schema_history 실측:
--     20260805.249  tank setting overhaul  success=1  2026-08-04 02:41:40 UTC
-- develop 에도 머지됐고(a1bd14f) 그 뒤 이상 보고가 없다.
--
-- develop 참조 0건 확인 (git grep, 2026-08-04):
--     프로덕션 read    0건   findAutoControl 은 통합 컬럼만 읽는다
--     프로덕션 write   2곳   TankSettingRepository.upsertAutoControl — 이 티켓이 제거
--     테스트          1건   DeviceControlApiTest.legacyColumnsAreAlsoWritten — 이 티켓이 제거
--     마이그레이션     2개   V20260803_229 · V20260805_249 — 역사이므로 고치지 않는다
--
-- ⚠️ 정본은 auto_control_ph_ammonia 하나다. 이 DROP 으로 사라지는 정보는 없다 —
--    -249 의 백필이 (ph OR ammonia) 를 이미 통합 컬럼에 옮겼고, 그 뒤의 모든 쓰기가
--    세 컬럼에 같은 값을 넣었다. 두 옛 컬럼은 통합 컬럼의 사본일 뿐이다.
--
-- ⚠️ 두 DROP 을 한 ALTER 문에 넣는다. 문장을 나누면 테이블을 두 번 재작성한다.
-- ---------------------------------------------------------------------
ALTER TABLE tank_setting
  DROP COLUMN auto_control_ph,
  DROP COLUMN auto_control_ammonia;
