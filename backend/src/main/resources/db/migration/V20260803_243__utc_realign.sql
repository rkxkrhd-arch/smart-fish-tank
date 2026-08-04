-- =============================================================================
-- S15P11E205-243  기존 시각을 UTC 로 되돌린다
--
-- 왜 필요한가
--   application.yml 의 JDBC URL 이 serverTimezone=Asia/Seoul 이었다. 그런데 MySQL 은
--   my.cnf 의 default-time-zone='+00:00' 로 UTC 이고 JVM 도 UTC 다. 드라이버만
--   "서버는 서울" 이라고 믿었다.
--
--     쓸 때   앱이 만든 06:27 UTC -> 드라이버가 서울로 옮겨 15:27 로 저장
--     읽을 때  15:27 -> 드라이버가 UTC 로 되돌려 06:27
--
--   왕복이 대칭이라 대부분의 조회는 맞아 보였다. 그래서 오래 안 들켰다.
--   드러난 곳은 alert 응답 하나 - 거기서는 컬럼을 UTC 로 전제하고 +09:00 을 붙이기 때문에
--   15:27 이 다시 +9 되어 다음날 00:27 로 나갔다. 사용자에게 9시간 미래로 보였다.
--
--   같은 커밋에서 URL 을 connectionTimeZone=UTC 로 고쳤다. 그러면 앞으로 들어오는 행은
--   진짜 UTC 다. 이 스크립트는 그 전에 쌓인 행을 같은 기준으로 맞춘다.
--
-- 🔴 실행 시점이 중요하다
--   Flyway 는 애플리케이션이 트래픽을 받기 전에 돈다. 그래서 이 UPDATE 가 볼 수 있는 행은
--   전부 "고치기 전" 에 쓰인 것이고, 고친 뒤에 쓰인 행이 섞일 여지가 없다.
--   Flyway 가 체크섬으로 한 번만 실행하므로 두 번 빼는 사고도 없다.
--
-- 🔴 col - INTERVAL 9 HOUR 는 서버에서 계산한다
--   드라이버가 값을 옮길 여지가 없다. 파라미터로 시각을 보내면 다시 변환이 끼어든다.
--
-- 파티션 안전성
--   sensor_reading 은 PARTITION BY RANGE COLUMNS(measured_at) 이고 경계가 월 단위다
--   (p2026_07 < '2026-08-01', p2026_08 < '2026-09-01', ...).
--   9시간을 빼면 8월 1일 00:00~09:00 행이 7월 파티션으로 넘어가는데 그 파티션은 이미 있다.
--   가장 이른 행이 2026-07-30 11:03 이라 7월 파티션 앞으로 빠져나가는 행도 없다.
--   MySQL 은 파티션 키를 바꾸는 UPDATE 에서 행을 알아서 옮긴다.
--
-- 손대지 않는 테이블
--   user · tank · tank_member · tank_livestock · tank_setting · marine_species ·
--   push_token · user_notification_setting · audit_log 의 created_at/updated_at 은
--   화면에도 질의 조건에도 쓰이지 않는 감사 흔적이라 9시간이 어긋나도 보이는 피해가 없다.
--   되돌릴 수 없는 UPDATE 의 범위를 넓히지 않는 쪽을 골랐다.
--
--   🔴 feeding_schedule.feed_time 은 절대 건드리면 안 된다. 그건 순간(instant)이 아니라
--      "매일 09:00" 이라는 벽시계다. 9시간을 빼면 급여 시각이 통째로 밀린다.
--      TIME 타입이라 이 스크립트의 대상에도 들어 있지 않지만, 여기 적어 둔다.
-- =============================================================================

-- ── 센서 원본 -----------------------------------------------------------------
-- measured_at 은 기기가 준 시각을 UTC 로 바꿔 넣은 값이고, received_at 은 서버가 받은 시각이다.
-- 둘 다 같은 드라이버를 지나왔으므로 같은 크기로 밀려 있다.
UPDATE sensor_reading
   SET measured_at = measured_at - INTERVAL 9 HOUR,
       received_at = received_at - INTERVAL 9 HOUR;

-- ── 롤업 버킷 -----------------------------------------------------------------
-- 버킷 경계도 같이 옮긴다. 원본만 옮기면 그래프에서 9시간 단차가 생긴다.
UPDATE sensor_reading_1m SET bucket_start = bucket_start - INTERVAL 9 HOUR;
UPDATE sensor_reading_1h SET bucket_start = bucket_start - INTERVAL 9 HOUR;
UPDATE sensor_reading_1d SET bucket_start = bucket_start - INTERVAL 9 HOUR;

-- ── 알림 ---------------------------------------------------------------------
-- triggered_at 이 사용자에게 직접 보이는 값이다. 나머지는 같은 사건의 부속 시각이라
-- 함께 옮기지 않으면 한 행 안에서 앞뒤가 뒤집힌다.
UPDATE alert
   SET triggered_at    = triggered_at    - INTERVAL 9 HOUR,
       created_at      = created_at      - INTERVAL 9 HOUR,
       measured_at     = CASE WHEN measured_at     IS NULL THEN NULL
                              ELSE measured_at     - INTERVAL 9 HOUR END,
       last_alert_at   = CASE WHEN last_alert_at   IS NULL THEN NULL
                              ELSE last_alert_at   - INTERVAL 9 HOUR END,
       acknowledged_at = CASE WHEN acknowledged_at IS NULL THEN NULL
                              ELSE acknowledged_at - INTERVAL 9 HOUR END,
       resolved_at     = CASE WHEN resolved_at     IS NULL THEN NULL
                              ELSE resolved_at     - INTERVAL 9 HOUR END;

UPDATE alert_read SET read_at = read_at - INTERVAL 9 HOUR;

-- ── 영상 판정 -----------------------------------------------------------------
-- detected_at 은 활동량 그래프의 시간축이다. Jetson 시계는 정확해서 기기 오차는 없지만,
-- 저장 경로가 같아 드라이버 변환은 똑같이 탔다.
UPDATE vision_result
   SET detected_at = detected_at - INTERVAL 9 HOUR,
       created_at  = created_at  - INTERVAL 9 HOUR;

-- ── 장치 상태 -----------------------------------------------------------------
-- updated_at 이 "몇 분 전 값인가" 를 판단하는 근거라 어긋나면 죽은 기기가 살아 보인다.
UPDATE actuator
   SET created_at = created_at - INTERVAL 9 HOUR,
       updated_at = updated_at - INTERVAL 9 HOUR;

UPDATE actuator_event
   SET started_at = started_at - INTERVAL 9 HOUR,
       created_at = created_at - INTERVAL 9 HOUR,
       ended_at   = CASE WHEN ended_at IS NULL THEN NULL
                         ELSE ended_at - INTERVAL 9 HOUR END;

-- ── 기기 생존 -----------------------------------------------------------------
-- last_seen_at 은 워치독이 오프라인 판정에 쓰는 값이다.
UPDATE device
   SET created_at   = created_at   - INTERVAL 9 HOUR,
       last_seen_at = CASE WHEN last_seen_at IS NULL THEN NULL
                           ELSE last_seen_at - INTERVAL 9 HOUR END;

UPDATE device_command SET created_at = created_at - INTERVAL 9 HOUR;
