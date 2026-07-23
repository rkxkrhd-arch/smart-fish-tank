-- =====================================================================
-- SmartFishTank — Flyway V1 초기 스키마 (S15P11E205-54)
-- ※ 임시 위치. -42 스켈레톤이 develop 에 merge 된 뒤
--    backend/src/main/resources/db/migration/V1__init.sql 로 이동한다.
-- 근거: docs/erd.sql + FIX-1 파티션. 해수 전용. UTC(DATETIME(3)).
-- 주의: `user` 는 MySQL 예약어라 백틱. sensor_reading 은 월별 RANGE 파티션.
-- =====================================================================

-- ---------- A. 사용자 · 소유권 ----------
CREATE TABLE `user` (
  user_id       BIGINT       NOT NULL AUTO_INCREMENT,
  email         VARCHAR(255) NOT NULL,
  password_hash VARCHAR(255) NOT NULL,
  nickname      VARCHAR(50)  NOT NULL,
  status        ENUM('ACTIVE','SUSPENDED') NOT NULL,
  created_at    DATETIME(3)  NOT NULL,
  updated_at    DATETIME(3)  NOT NULL,
  PRIMARY KEY (user_id),
  UNIQUE KEY uq_user_email (email)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE tank (
  tank_id      BIGINT       NOT NULL AUTO_INCREMENT,
  owner_id     BIGINT       NOT NULL,
  name         VARCHAR(100) NOT NULL,
  tank_size    ENUM('CUBE_30','CUBE_45','JA2_STANDARD','JA2_MEDIUM','JA2_WIDE'),
  volume_liter INT,
  setup_date   DATE,
  description  VARCHAR(255),
  created_at   DATETIME(3)  NOT NULL,
  updated_at   DATETIME(3)  NOT NULL,
  PRIMARY KEY (tank_id),
  KEY idx_owner (owner_id),
  CONSTRAINT fk_tank_owner FOREIGN KEY (owner_id) REFERENCES `user`(user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE tank_member (
  id         BIGINT      NOT NULL AUTO_INCREMENT,
  tank_id    BIGINT      NOT NULL,
  user_id    BIGINT      NOT NULL,
  created_at DATETIME(3) NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uq_member (tank_id, user_id),
  KEY idx_member_user (user_id),
  CONSTRAINT fk_member_tank FOREIGN KEY (tank_id) REFERENCES tank(tank_id),
  CONSTRAINT fk_member_user FOREIGN KEY (user_id) REFERENCES `user`(user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ---------- B. 게이트웨이 · 푸시 ----------
CREATE TABLE device (
  device_id    BIGINT       NOT NULL AUTO_INCREMENT,
  tank_id      BIGINT       NOT NULL,
  device_type  ENUM('RPI5','JETSON') NOT NULL,
  api_key_hash VARCHAR(255) NOT NULL,
  status       ENUM('ACTIVE','REVOKED') NOT NULL,
  last_seen_at DATETIME(3),
  created_at   DATETIME(3)  NOT NULL,
  PRIMARY KEY (device_id),
  KEY idx_device_tank (tank_id),
  CONSTRAINT fk_device_tank FOREIGN KEY (tank_id) REFERENCES tank(tank_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE push_token (
  token_id   BIGINT       NOT NULL AUTO_INCREMENT,
  user_id    BIGINT       NOT NULL,
  fcm_token  VARCHAR(255) NOT NULL,
  platform   ENUM('ANDROID') NOT NULL,
  created_at DATETIME(3)  NOT NULL,
  updated_at DATETIME(3)  NOT NULL,
  PRIMARY KEY (token_id),
  UNIQUE KEY uq_fcm_token (fcm_token),
  KEY idx_token_user (user_id),
  CONSTRAINT fk_token_user FOREIGN KEY (user_id) REFERENCES `user`(user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ---------- C. 액추에이터 · 명령 ----------
CREATE TABLE actuator (
  actuator_id    BIGINT       NOT NULL AUTO_INCREMENT,
  tank_id        BIGINT       NOT NULL,
  type           ENUM('HEATER','COOLING_FAN','AIR_PUMP','FEEDER') NOT NULL,
  name           VARCHAR(50)  NOT NULL,
  current_state  ENUM('ON','OFF','UNKNOWN') NOT NULL,
  feed_g_per_sec DECIMAL(6,3),
  created_at     DATETIME(3)  NOT NULL,
  updated_at     DATETIME(3)  NOT NULL,
  PRIMARY KEY (actuator_id),
  KEY idx_actuator_tank (tank_id),
  CONSTRAINT fk_actuator_tank FOREIGN KEY (tank_id) REFERENCES tank(tank_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE actuator_event (
  event_id    BIGINT      NOT NULL AUTO_INCREMENT,
  actuator_id BIGINT      NOT NULL,
  action      ENUM('ON','OFF') NOT NULL,
  cause       ENUM('SCHEDULE','MANUAL','AUTO') NOT NULL,
  cause_ref   VARCHAR(100),
  started_at  DATETIME(3) NOT NULL,
  ended_at    DATETIME(3),
  result      ENUM('SUCCESS','FAILED') NOT NULL,
  amount_g    DECIMAL(6,2),
  created_at  DATETIME(3) NOT NULL,
  PRIMARY KEY (event_id),
  KEY idx_event_actuator_time (actuator_id, started_at),
  CONSTRAINT fk_event_actuator FOREIGN KEY (actuator_id) REFERENCES actuator(actuator_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE device_command (
  command_id        BIGINT      NOT NULL AUTO_INCREMENT,
  tank_id           BIGINT      NOT NULL,
  actuator_id       BIGINT,
  issued_by         BIGINT      NOT NULL,
  command_type      ENUM('TURN_ON','TURN_OFF','FEED_NOW','SET_TARGET_TEMP') NOT NULL,
  payload           JSON,
  validation_result ENUM('ACCEPTED','REJECTED') NOT NULL,
  reject_reason     VARCHAR(255),
  dispatch_status   ENUM('SENT','FAILED','PENDING') NOT NULL,
  created_at        DATETIME(3) NOT NULL,
  PRIMARY KEY (command_id),
  KEY idx_command_tank_time (tank_id, created_at),
  CONSTRAINT fk_command_tank     FOREIGN KEY (tank_id)     REFERENCES tank(tank_id),
  CONSTRAINT fk_command_actuator FOREIGN KEY (actuator_id) REFERENCES actuator(actuator_id),
  CONSTRAINT fk_command_user     FOREIGN KEY (issued_by)   REFERENCES `user`(user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ---------- D. 시계열 (FIX-1 / FIX-2) ----------
-- sensor_type: TEMPERATURE/PH/AMMONIA/WATER_LEVEL 실측, SALINITY 파생(계산 후 저장)
-- status: 센서별 파생레벨 (AMMONIA=SAFE/ALERT/ALARM/TOXIC, SALINITY=낮다/적정/높다, 그 외=NORMAL/WARNING/CRITICAL)
-- 파티션 테이블이라 FK 불가 → tank 관계는 애플리케이션 레벨 보장.
-- 굴러가는 파티션 add/DROP 은 런타임 @Scheduled+ShedLock 잡(FIX-1 ⑤) — 여기 없음.
CREATE TABLE sensor_reading (
  id          BIGINT        NOT NULL AUTO_INCREMENT,
  tank_id     BIGINT        NOT NULL,
  sensor_type ENUM('TEMPERATURE','PH','AMMONIA','WATER_LEVEL','SALINITY') NOT NULL,
  `value`     DECIMAL(10,4) NOT NULL,
  unit        VARCHAR(10)   NOT NULL,
  status      VARCHAR(20)   NOT NULL,
  measured_at DATETIME(3)   NOT NULL,
  received_at DATETIME(3)   NOT NULL,
  PRIMARY KEY (id, measured_at),
  UNIQUE KEY uq_reading (tank_id, sensor_type, measured_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
PARTITION BY RANGE COLUMNS(measured_at) (
  PARTITION p2026_07 VALUES LESS THAN ('2026-08-01'),
  PARTITION p2026_08 VALUES LESS THAN ('2026-09-01'),
  PARTITION p2026_09 VALUES LESS THAN ('2026-10-01'),
  PARTITION pmax     VALUES LESS THAN (MAXVALUE)
);

CREATE TABLE sensor_reading_1m (
  tank_id      BIGINT        NOT NULL,
  sensor_type  ENUM('TEMPERATURE','PH','AMMONIA','WATER_LEVEL','SALINITY') NOT NULL,
  bucket_start DATETIME      NOT NULL,
  avg_value    DECIMAL(10,4),
  min_value    DECIMAL(10,4),
  max_value    DECIMAL(10,4),
  sample_count INT,
  PRIMARY KEY (tank_id, sensor_type, bucket_start)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE sensor_reading_1h (
  tank_id      BIGINT        NOT NULL,
  sensor_type  ENUM('TEMPERATURE','PH','AMMONIA','WATER_LEVEL','SALINITY') NOT NULL,
  bucket_start DATETIME      NOT NULL,
  avg_value    DECIMAL(10,4),
  min_value    DECIMAL(10,4),
  max_value    DECIMAL(10,4),
  sample_count INT,
  PRIMARY KEY (tank_id, sensor_type, bucket_start)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE sensor_reading_1d (
  tank_id      BIGINT        NOT NULL,
  sensor_type  ENUM('TEMPERATURE','PH','AMMONIA','WATER_LEVEL','SALINITY') NOT NULL,
  bucket_start DATETIME      NOT NULL,
  avg_value    DECIMAL(10,4),
  min_value    DECIMAL(10,4),
  max_value    DECIMAL(10,4),
  sample_count INT,
  PRIMARY KEY (tank_id, sensor_type, bucket_start)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ---------- E. 알림 ----------
CREATE TABLE alert (
  alert_id        BIGINT       NOT NULL AUTO_INCREMENT,
  tank_id         BIGINT       NOT NULL,
  alert_type      ENUM('WATER_QUALITY','LEAK','SENSOR','DEVICE','BEHAVIOR') NOT NULL,
  sensor_type     ENUM('TEMPERATURE','PH','AMMONIA','WATER_LEVEL','SALINITY'),
  severity        ENUM('INFO','WARNING','CRITICAL') NOT NULL,
  status          ENUM('OPEN','ACKNOWLEDGED','RESOLVED') NOT NULL,
  message         VARCHAR(255) NOT NULL,
  triggered_at    DATETIME(3)  NOT NULL,
  last_alert_at   DATETIME(3)  NOT NULL,
  acknowledged_by BIGINT,
  acknowledged_at DATETIME(3),
  resolved_at     DATETIME(3),
  created_at      DATETIME(3)  NOT NULL,
  PRIMARY KEY (alert_id),
  KEY idx_alert_tank_status (tank_id, status),
  KEY idx_alert_dedup (tank_id, alert_type, sensor_type),
  CONSTRAINT fk_alert_tank FOREIGN KEY (tank_id)         REFERENCES tank(tank_id),
  CONSTRAINT fk_alert_ack  FOREIGN KEY (acknowledged_by) REFERENCES `user`(user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ---------- F. 설정 · 급여 ----------
CREATE TABLE tank_setting (
  tank_id              BIGINT      NOT NULL,
  target_temp_min      DECIMAL(10,4),
  target_temp_max      DECIMAL(10,4),
  target_ph_min        DECIMAL(10,4),
  target_ph_max        DECIMAL(10,4),
  target_salinity_min  DECIMAL(10,4),
  target_salinity_max  DECIMAL(10,4),
  baseline_salinity    DECIMAL(10,4),
  baseline_water_level DECIMAL(10,4),
  baseline_at          DATETIME(3),
  auto_control_enabled BOOLEAN     NOT NULL DEFAULT TRUE,
  alert_config         JSON,
  updated_by           BIGINT,
  updated_at           DATETIME(3) NOT NULL,
  PRIMARY KEY (tank_id),
  CONSTRAINT fk_setting_tank FOREIGN KEY (tank_id)    REFERENCES tank(tank_id),
  CONSTRAINT fk_setting_user FOREIGN KEY (updated_by) REFERENCES `user`(user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE feeding_schedule (
  schedule_id BIGINT       NOT NULL AUTO_INCREMENT,
  tank_id     BIGINT       NOT NULL,
  feed_time   TIME         NOT NULL,
  amount_g    DECIMAL(6,2) NOT NULL,
  active      BOOLEAN      NOT NULL DEFAULT TRUE,
  created_by  BIGINT,
  created_at  DATETIME(3)  NOT NULL,
  updated_at  DATETIME(3)  NOT NULL,
  PRIMARY KEY (schedule_id),
  KEY idx_feed_tank (tank_id),
  CONSTRAINT fk_feed_tank FOREIGN KEY (tank_id)    REFERENCES tank(tank_id),
  CONSTRAINT fk_feed_user FOREIGN KEY (created_by) REFERENCES `user`(user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ---------- G. AI 리포트 · 비전 ----------
CREATE TABLE ai_report (
  report_id      BIGINT      NOT NULL AUTO_INCREMENT,
  tank_id        BIGINT      NOT NULL,
  alert_id       BIGINT      NOT NULL,
  status         ENUM('PENDING','READY','FAILED') NOT NULL,
  analysis       TEXT,
  recommendation TEXT,
  input_context  JSON,
  model          VARCHAR(50),
  generated_at   DATETIME(3),
  created_at     DATETIME(3) NOT NULL,
  PRIMARY KEY (report_id),
  UNIQUE KEY uq_report_alert (alert_id),
  KEY idx_report_tank_time (tank_id, created_at),
  CONSTRAINT fk_report_tank  FOREIGN KEY (tank_id)  REFERENCES tank(tank_id),
  CONSTRAINT fk_report_alert FOREIGN KEY (alert_id) REFERENCES alert(alert_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Jetson 비전 결과(가벼운 지표만, 스냅샷/증거이미지 폐기). MQTT: smartfishtank/{tankId}/vision(QoS1).
-- BEHAVIOR alert 트리거 소스(abnormal_behavior=true).
CREATE TABLE vision_result (
  vision_id         BIGINT       NOT NULL AUTO_INCREMENT,
  tank_id           BIGINT       NOT NULL,
  activity_level    INT,
  object_count      INT,
  abnormal_behavior BOOLEAN,
  behavior_note     VARCHAR(255),
  model             VARCHAR(50),
  detected_at       DATETIME(3)  NOT NULL,
  created_at        DATETIME(3)  NOT NULL,
  PRIMARY KEY (vision_id),
  KEY idx_vision_tank_time (tank_id, detected_at),
  CONSTRAINT fk_vision_tank FOREIGN KEY (tank_id) REFERENCES tank(tank_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ---------- H. 레퍼런스 · 합사 ----------
CREATE TABLE marine_species (
  species_id      BIGINT       NOT NULL AUTO_INCREMENT,
  common_name     VARCHAR(100) NOT NULL,
  scientific_name VARCHAR(100),
  min_tank_liter  INT,
  temp_min        DECIMAL(5,2),
  temp_max        DECIMAL(5,2),
  ph_min          DECIMAL(4,2),
  ph_max          DECIMAL(4,2),
  salinity_min    DECIMAL(5,2),
  salinity_max    DECIMAL(5,2),
  aggression      ENUM('PEACEFUL','SEMI_AGGRESSIVE','AGGRESSIVE'),
  diet            ENUM('OMNIVORE','CARNIVORE','HERBIVORE'),
  reef_safe       BOOLEAN,
  care_level      ENUM('EASY','MEDIUM','HARD'),
  care_note       VARCHAR(500),
  created_at      DATETIME(3)  NOT NULL,
  PRIMARY KEY (species_id),
  UNIQUE KEY uq_species_name (common_name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE tank_livestock (
  livestock_id BIGINT      NOT NULL AUTO_INCREMENT,
  tank_id      BIGINT      NOT NULL,
  species_id   BIGINT      NOT NULL,
  nickname     VARCHAR(50),
  quantity     INT         NOT NULL DEFAULT 1,
  added_at     DATETIME(3) NOT NULL,
  created_at   DATETIME(3) NOT NULL,
  PRIMARY KEY (livestock_id),
  KEY idx_livestock_tank (tank_id),
  KEY idx_livestock_species (species_id),
  CONSTRAINT fk_livestock_tank    FOREIGN KEY (tank_id)    REFERENCES tank(tank_id),
  CONSTRAINT fk_livestock_species FOREIGN KEY (species_id) REFERENCES marine_species(species_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ---------- I. 감사 ----------
CREATE TABLE audit_log (
  audit_id     BIGINT      NOT NULL AUTO_INCREMENT,
  actor_id     BIGINT,
  action       ENUM('MANUAL_CONTROL','SETTING_CHANGE','ALERT_ACK') NOT NULL,
  target_type  VARCHAR(50) NOT NULL,
  target_id    BIGINT,
  before_value JSON,
  after_value  JSON,
  created_at   DATETIME(3) NOT NULL,
  PRIMARY KEY (audit_id),
  KEY idx_audit_actor_time (actor_id, created_at),
  KEY idx_audit_target (target_type, target_id),
  CONSTRAINT fk_audit_actor FOREIGN KEY (actor_id) REFERENCES `user`(user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
