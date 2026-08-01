-- =====================================================================
-- V20260801_1 — alert 판정값 컬럼 추가 + tank 1 어종 시드 (S15P11E205-186)
--
-- 두 가지 일을 한 파일에서 한다. 둘 다 "더하기"(ADD COLUMN · INSERT)라 기존 코드를
-- 깨뜨리지 않고, 판정 엔진 한 기능의 선행 조건이라 갈라 놓을 이유가 없다.
--
-- 파일명에 둘 다 적은 이유 — 나중에 flyway_schema_history 만 보고 무엇이 들어갔는지
-- 알 수 있어야 한다. 이름이 한쪽만 말하면 나머지 하나는 영원히 안 보인다.
-- =====================================================================


-- ---------------------------------------------------------------------
-- 1. alert 에 "판정 시점의 값" 을 남긴다
--
-- 푸시가 도착하는 시점에 앱은 백그라운드거나 꺼져 있다. 사용자가 알림을 눌러
-- MQTT 에 재연결해도 그때는 이미 값이 바뀌어 있다.
--
--   14:02  28.0도에서 위험 판정 → 발송
--   14:09  사용자가 알림을 누름 → 재연결 → 25.5도 (이미 회복)
--          알림은 "위험" 인데 화면은 정상이다
--
-- 지금은 값이 message VARCHAR(255) 문장 안에만 있어서
-- "지난주 위험 알림의 평균 수온" 같은 조회가 불가능하고 LLM 리포트도 파싱이 필요하다.
-- triggered_at 으로 sensor_reading 을 조인해 복구하는 방법은 쓸 수 없다 —
-- 판정 시각과 측정 시각이 같다는 보장이 없다(아래 ⚠️ 참조).
--
-- DECIMAL(10,4) 는 sensor_reading.`value` 와 같은 정밀도다. 복사에서 반올림이 없다.
--
-- NULL 을 허용하는 이유 — 값이 없는 알림이 있다.
--   · 기기 연결 끊김(DEVICE_OFFLINE) — 애초에 측정값이 없다
--   · 암모니아 — 단계(SAFE/ALERT/ALARM/TOXIC)로 오고 sensor_reading.`value` 에는
--     서수(0~3)가 들어 있다. 그 서수를 measured_value 에 넣으면 "평균 2.0" 같은
--     물리적으로 무의미한 집계가 만들어진다. 등급은 severity 와 message 가 들고 있다.
--
-- ⚠️ measured_at 으로 시간 조건 조회를 하지 마라. Pico 시계가 +9시간 미래다
--    (clockSkewSeconds 32399 실측). triggered_at 보다 measured_at 이 미래로 저장된다.
--    HW 가 시계를 고칠 때까지 이 컬럼은 진단용이다.
--    근거: TelemetryMapper.warnIfClockSkewed · SensorQueryService 의 ageSeconds 주석
-- ---------------------------------------------------------------------
ALTER TABLE alert
  ADD COLUMN measured_value DECIMAL(10,4) NULL COMMENT '판정 시점의 센서값. 값이 없는 알림은 NULL',
  ADD COLUMN measured_at    DATETIME(3)   NULL COMMENT '그 값의 측정 시각(UTC). 기기 시계 오차 주의';


-- ---------------------------------------------------------------------
-- 2. 표시 등급(stage) 과 방향(direction) — FE 알림 요청서 반영
--
-- severity 3단계로는 암모니아 ALARM 과 TOXIC 을 구분해 되살릴 수 없다. 둘 다 CRITICAL 로
-- 접히기 때문이다. 그래서 표시용 4단계 축을 따로 둔다.
--
--   수온 · pH · 저수위 · 급여 · 행동   severity 3단계로 충분하다
--     INFO → NORMAL · WARNING → CAUTION · CRITICAL → DANGER
--   암모니아만 4단계다
--     SAFE → NORMAL · ALERT → CAUTION · ALARM → WARNING · TOXIC → DANGER
--
--   즉 stage='WARNING' 은 지금 암모니아 ALARM 에서만 나온다. severity 축의 WARNING 과
--   이름은 같지만 다른 축이다 — severity 는 처리 긴급도, stage 는 화면 표시 등급이다.
--
-- ⚠️ NOT NULL 인데 DEFAULT 가 없다. alert 이 0행이라(실측) 기존 행을 채울 일이 없고,
--    이 컬럼을 쓰는 코드와 같은 MR 로 나가므로 배포 시점에도 0행이다.
--    DEFAULT 를 두면 코드가 stage 를 안 채워도 조용히 'NORMAL' 이 들어가 버린다.
--
-- direction 은 FE 계약값 UP/DOWN 이다. 백엔드 내부의 ABOVE/BELOW 를 그대로 쓰지 않는다 —
-- 이 컬럼과 푸시 payload 가 같은 어휘여야 FE 가 두 경로를 하나로 다룬다.
-- 방향이 의미 없는 알림(암모니아 단계 · 기기 연결 · 급여)은 NULL 이다.
-- ---------------------------------------------------------------------
ALTER TABLE alert
  ADD COLUMN stage     ENUM('NORMAL','CAUTION','WARNING','DANGER') NOT NULL
             COMMENT '화면 표시 등급. 암모니아 4단계를 담기 위해 severity 와 별도 축이다',
  ADD COLUMN direction ENUM('UP','DOWN') NULL
             COMMENT '임계를 어느 쪽으로 벗어났나. 방향이 없는 알림은 NULL';


-- ---------------------------------------------------------------------
-- 3. alert_type 에 FEEDING 추가
--
-- ⚠️ 반드시 목록 "끝" 에 붙인다. ENUM 은 내부적으로 1부터의 정수로 저장돼 순서가 곧 값이다.
--    중간에 끼워 넣으면 기존 행의 의미가 통째로 밀린다.
--
-- 현재 4값의 유래 — V1 이 5값이었고 V20260730_1 이 BEHAVIOR 를 제거했다(S15P11E205-107).
-- BEHAVIOR 를 되살리지 마라. 트리거 소스인 vision_result.abnormal_behavior 가 사라졌다.
-- ---------------------------------------------------------------------
ALTER TABLE alert
  MODIFY COLUMN alert_type
  ENUM('WATER_QUALITY','LEAK','SENSOR','DEVICE','FEEDING') NOT NULL;


-- ---------------------------------------------------------------------
-- 4. tank 1 에 흰동가리 1마리
--
-- tank 1 은 실제 물리 어항이고 흰동가리가 들어 있다. 그런데 tank_livestock 이 0행이라
-- 도감 범위(marine_species.temp_min/max)를 뽑을 수 없어 판정이 통째로 돌지 않는다.
-- 빠진 사실을 채우는 것이지 가짜 데이터가 아니다.
--
-- 🔴 species_id 를 하드코딩하지 않는다. AUTO_INCREMENT 라 시드 순서에 따라 밀려
--    같은 흰동가리가 EC2 에서는 39, 로컬에서는 36 이다. 반드시 이름으로 조회한다.
--
-- 🔴 ON DUPLICATE KEY UPDATE 를 쓰지 않는다. tank_livestock 에는 UNIQUE 제약이
--    하나도 없다(PK 는 AUTO_INCREMENT livestock_id, 나머지는 비유니크 KEY 2개).
--    그래서 그 절은 절대 발동하지 않고 "멱등하다" 는 착각만 남긴다.
--    EC2 는 온보딩(-221)이 이미 돌고 있어 tank 1 에 흰동가리 행이 있을 수 있고,
--    그러면 중복 행이 하나 더 생긴다. NOT EXISTS 가 실제로 막아주는 유일한 형태다.
-- ---------------------------------------------------------------------
INSERT INTO tank_livestock (tank_id, species_id, quantity, added_at, created_at)
SELECT 1, s.species_id, 1, NOW(3), NOW(3)
  FROM marine_species s
 WHERE s.common_name = '흰동가리'
   AND EXISTS (SELECT 1 FROM tank WHERE tank_id = 1)
   AND NOT EXISTS (SELECT 1
                     FROM tank_livestock l
                    WHERE l.tank_id = 1
                      AND l.species_id = s.species_id);
