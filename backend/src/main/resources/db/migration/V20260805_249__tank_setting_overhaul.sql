-- =====================================================================
-- V20260805_249 — tank_setting 재정비 (S15P11E205-249)
--
--   ① 급여 설정 흡수        feed_time · feed_amount_g · feed_active ADD
--   ② ph/암모니아 통합       auto_control_ph_ammonia ADD + 백필
--   ③ 죽은 컬럼 정리         9개 DROP
--   ④ feeding_schedule       데이터 이전 후 DROP TABLE
--
-- 조사 근거 (EC2 실측 2026-08-04, 전 10행)
--   target_temp_min/max · target_ph_min/max · target_salinity_min/max
--   baseline_water_level · alert_config          → 전 행 NULL
--   auto_control_enabled                         → 전 행 1 (V1 의 DEFAULT TRUE)
--   auto_control_temperature/ph/ammonia/water_level → tank1 만 1, 나머지 0
--   feeding_schedule                             → 0행
-- =====================================================================


-- ---------------------------------------------------------------------
-- ① 급여 설정을 tank_setting 으로 흡수
--
-- 왜 옮기나 — feeding_schedule 은 어항당 N개 예약을 담도록 만들었지만
--   · 앱 화면에 예약 목록 UI 가 없다 (시각 1개 피커 · mobile/app/manual-control.tsx)
--   · 엔드포인트 4개 중 FE 가 부르는 것이 0개다
--   · CRUD·발행 계층에 테스트가 0건이다
--   · 예약 이력 기록이 uq_event_cause(actuator_id, cause_ref) UNIQUE 에 막혀
--     같은 예약의 2회차부터 폐기된다 (FeederResultMapper 가 cause_ref 를
--     "schedule:{고정 id}" 로 만든다). 즉 N개 예약이 실제로 동작한 적이 없다
--
-- 어항당 1행 테이블이라 "예약 1개" 가 되고, 그게 화면 모양과 일치한다.
--
-- 🔴 feed_time 은 TIME(벽시계)이다 — UTC 정렬 대상이 아니다.
--    V20260803_243 이 22개 컬럼을 -9시간 시프트할 때 feeding_schedule.feed_time 을
--    일부러 제외한 것과 같은 이유다. "매일 18:00" 은 순간이 아니라 반복 규칙이다.
--
-- feed_active 를 NOT NULL DEFAULT FALSE 로 두는 이유 — 설정한 적 없는 어항이
-- "자동 급여 켜짐" 으로 보이면 안 된다. 하드웨어의 Safe first boot 과 같은 규칙이고
-- auto_control_* 4개(V20260803_229)가 이미 이 규칙을 쓴다.
-- ---------------------------------------------------------------------
ALTER TABLE tank_setting
  ADD COLUMN feed_time     TIME         NULL              AFTER baseline_at,
  ADD COLUMN feed_amount_g DECIMAL(6,2) NULL              AFTER feed_time,
  ADD COLUMN feed_active   BOOLEAN      NOT NULL DEFAULT FALSE AFTER feed_amount_g;


-- ---------------------------------------------------------------------
-- ② ph · 암모니아 통합 — ADD + 백필만 한다
--
-- 왜 합치나 — 펌웨어에서 두 축이 같은 장치를 움직인다.
--   smartFishTank_HW/auto_control.py:73   "air": {"ph": False, "ammonia": False}
--   smartFishTank_HW/auto_control.py:137  "air": any(self.requests["air"].values())
--
--   any() 라 OR 다. ph 를 꺼도 ammonia 가 켜져 있으면 에어펌프는 계속 돈다.
--   즉 두 값을 독립으로 두는 것이 화면에서 지킬 수 없는 약속이었다.
--
-- 🔴 이 컬럼명을 MQTT 로 그대로 보내지 않는다.
--    control_config.py:129 가 CONTROL_KEYS("temperature","ph","ammonia","waterLevel")
--    밖의 키를 만나면 ValueError 로 메시지 전체를 버린다.
--    발행 시 TankSettingPublisher 가 ph·ammonia 두 키로 펼친다 → HW 변경 0.
--
-- 백필을 OR 로 하는 이유 — 둘 중 하나라도 켜져 있었다면 에어펌프는 돌고 있었다.
-- AND 로 하면 실제로 돌던 장치가 꺼진 것으로 기록된다.
--
-- 🔴 옛 컬럼(auto_control_ph · auto_control_ammonia)을 지금 DROP 하지 않는다.
--    배포가 실패해 옛 앱이 되살아나면 없는 컬럼을 찾다 터진다.
--    ADD 는 되돌릴 수 있고 DROP 은 되돌릴 수 없다 — V20260803_229 와 같은 원칙이다.
--    이 MR 이 배포되어 안정화된 뒤 후속 티켓에서 DROP 한다.
-- ---------------------------------------------------------------------
ALTER TABLE tank_setting
  ADD COLUMN auto_control_ph_ammonia BOOLEAN NOT NULL DEFAULT FALSE
    AFTER auto_control_temperature;

UPDATE tank_setting
   SET auto_control_ph_ammonia = (auto_control_ph OR auto_control_ammonia);


-- ---------------------------------------------------------------------
-- ③ feeding_schedule 데이터 이전
--
-- EC2 는 0행이지만 로컬·다른 환경에는 있을 수 있다.
--
-- 🔴 어항당 예약이 2개 이상이면 나머지는 버려진다.
--    schedule_id 가 가장 작은(먼저 만든) 활성 예약 하나만 옮긴다.
--    조용히 줄이지 않기 위해 이 사실을 여기 적어 둔다 — 되돌릴 수 없다.
--    EC2 0행 · 로컬 개발자 데이터뿐이라 감수한다.
--
-- 활성 예약이 없으면 UPDATE 대상이 없어 feed_active 는 DEFAULT FALSE 로 남는다.
-- ---------------------------------------------------------------------
UPDATE tank_setting ts
  JOIN feeding_schedule fs
    ON fs.schedule_id = (
         SELECT MIN(inner_fs.schedule_id)
           FROM feeding_schedule inner_fs
          WHERE inner_fs.tank_id = ts.tank_id
            AND inner_fs.active = TRUE
       )
   SET ts.feed_time     = fs.feed_time,
       ts.feed_amount_g = fs.amount_g,
       ts.feed_active   = TRUE,
       ts.updated_at    = UTC_TIMESTAMP(3);


-- ---------------------------------------------------------------------
-- ④ 죽은 컬럼 정리 — 9개
--
-- Flyway 규칙 ③("빼기는 develop 참조 0건 확인 후") 통과 근거:
--   · target_* 6개          Java 참조 0건. javadoc 언급만 (SensorType.java:9)
--   · alert_config           Java 참조 0건. javadoc 언급만 (TankSettingRepository.java:26)
--   · auto_control_enabled   Java 참조 0건 (V20260803_229 가 이미 확인)
--   · updated_by             🔴 참조 1건 — TankSettingRepository.upsertAutoControl 이
--                            INSERT 한다. 같은 MR 에서 그 코드를 함께 고친다
--
-- V20260803_229 가 걸어 둔 선행 조건("형제 브랜치 -189/-190/-195/-228 MR 이
-- 모두 머지된 뒤")은 충족됐다. 넷 다 develop 에 있고, tank_setting 을 건드리는
-- 열린 브랜치는 0건이다(2026-08-04 확인).
--
-- 🔴 auto_control_enabled 를 최우선으로 지운다.
--    DEFAULT 1 이라 전 행이 1 인데, 정본인 4개 축은 DEFAULT 0 이라 전 행이 0 이다.
--    이 컬럼을 보고 판단하면 정반대 결론이 나온다.
--
-- 남기는 것
--   baseline_water_level   지금 미사용이지만 WaterLevelGeometry:36 이 "이 컬럼을 채우면
--                          접점 높이 추정이 정확해진다" 를 설계로 남겨 뒀다. 지우면 길이 막힌다
--   baseline_at            염도 기준 시점. 재환산 추적에 쓴다
--   updated_at             NOT NULL 감사 컬럼
--
-- updated_by 를 지우면 설정 변경의 주체 기록이 사라진다. audit_log 테이블도
-- 미사용이라 대체 경로가 없다 — 사용자 결정(2026-08-04)이다.
-- ---------------------------------------------------------------------
ALTER TABLE tank_setting DROP FOREIGN KEY fk_setting_user;

ALTER TABLE tank_setting
  DROP COLUMN updated_by,
  DROP COLUMN target_temp_min,
  DROP COLUMN target_temp_max,
  DROP COLUMN target_ph_min,
  DROP COLUMN target_ph_max,
  DROP COLUMN target_salinity_min,
  DROP COLUMN target_salinity_max,
  DROP COLUMN alert_config,
  DROP COLUMN auto_control_enabled;


-- ---------------------------------------------------------------------
-- ⑤ feeding_schedule 테이블 제거
--
-- 이 테이블을 참조하는 FK 는 없다(2026-08-04 information_schema 확인).
-- actuator_event · device_command 는 schedule_id 를 FK 로 걸지 않는다 —
-- 상관관계를 cause_ref 문자열로만 남겼기 때문이다.
--
-- 🔴 DROP TABLE 은 되돌릴 수 없다. EC2 0행을 확인하고 실행한다.
-- ---------------------------------------------------------------------
DROP TABLE feeding_schedule;
