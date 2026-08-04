-- ---------------------------------------------------------------------
-- 급여 제어 도메인 선행 조건 (S15P11E205-195)
--
-- 하는 일 2가지
--   ① tank_id=1 의 FEEDER actuator 1행 시드
--   ② actuator_event 에 UNIQUE (actuator_id, cause_ref)
--
-- ⚠️ alert 계열 테이블은 건드리지 않는다. S15P11E205-186/189 소유다.
-- ---------------------------------------------------------------------

-- ① FEEDER actuator 시드
--
-- 왜 필요한가 — actuator 가 0행이면 device_command.actuator_id 와
-- actuator_event.actuator_id 가 FK 라 INSERT 가 ERROR 1452 로 거부된다.
-- 급여 명령을 한 건도 기록할 수 없으므로 코드보다 이것이 먼저다.
--
-- 멱등성 — ON DUPLICATE KEY UPDATE 를 쓰지 않는 이유:
--   그 관용구는 PK 를 직접 명시할 때만 성립한다. actuator_id 는 AUTO_INCREMENT 라
--   PK 를 주지 않으면 중복 판정 자체가 일어나지 않아 실행할 때마다 새 행이 생긴다.
--   "이 어항에 FEEDER 가 이미 있으면 넣지 않는다" 를 조건으로 직접 쓴다.
--
-- current_state='UNKNOWN' 인 이유 — 아직 status/feeder 를 한 번도 받은 적이 없다.
--   'OFF' 로 두면 "꺼져 있음을 확인했다" 는 거짓말이 DB 에 박힌다.
--
-- feed_g_per_sec 을 NULL 로 두는 이유 — HW 실측값을 받지 못했다.
--   임의값을 넣으면 그 숫자가 근거 있는 값처럼 굳어진다. NULL 이어야
--   FeedAmountConverter 가 "계수 없음" 을 구분해 명령 발행을 막을 수 있다.
INSERT INTO actuator (tank_id, type, name, current_state, feed_g_per_sec, created_at, updated_at)
SELECT 1, 'FEEDER', '급여기', 'UNKNOWN', NULL, NOW(3), NOW(3)
 WHERE NOT EXISTS (
     SELECT 1 FROM actuator WHERE tank_id = 1 AND type = 'FEEDER'
 );

-- ② 급여 결과 중복 적재 방어
--
-- MQTT QoS 1 은 at-least-once 라 같은 commands/result 가 두 번 도착한다.
-- 없으면 재전송마다 actuator_event 가 한 줄씩 늘어 급여 이력이 부풀려진다.
--
-- ⚠️ MySQL 의 UNIQUE 는 NULL 을 서로 다른 값으로 본다.
--    cause_ref 가 NULL 인 행(대응하는 명령이 없는 실행)은 몇 개든 들어간다.
--    버그가 아니라 의도적으로 이용하는 성질이다 — 막으면 예약 급여 결과를 저장할 수 없다.
--
-- action 을 키에 넣지 않은 이유 — 급여는 항상 'ON' 이라 식별에 기여하지 않는다.
ALTER TABLE actuator_event
    ADD CONSTRAINT uq_event_cause UNIQUE (actuator_id, cause_ref);
