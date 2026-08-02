-- S15P11E205-190 · 사용자 단위 알림 설정
--
-- 어항 단위가 아니라 사용자 단위다. "알림이 시끄러워서 껐다" 는 개인 취향이지
-- 어항의 속성이 아니라서, tank_setting.alert_config 를 쓰지 않고 새 테이블을 만든다.
-- (지라 티켓 요약의 tank_setting·alert_config 표현은 낡았다 — 2026-08-01 팀 결정으로 바뀌었다)
--
-- ⚠️ 파일명 규칙 (2026-08-02 관제탑 통일) — V20260802_<티켓번호>__<설명>
--
--    develop 은 out-of-order 가 켜져 있어 번호 순서는 무관하다. 진짜 위험은 파일명 충돌이다.
--    여덟 세션이 동시에 도는데 서로 무엇을 썼는지 알 방법이 없어서,
--    날짜+순번 방식이면 여럿이 같은 번호를 집는다(실제로 세 세션이 제각각이었다).
--    티켓 번호는 세상에 하나뿐이라 충돌이 구조적으로 불가능하다.
--
--    같은 규칙의 형제들:  V20260802_189__alert_read · V20260802_228__sensor_reading_received_at_index
--
-- ⚠️ alert 테이블은 건드리지 않는다. V20260801_1(알림 엔진)이 ALTER 3회를 잡고 있다.

CREATE TABLE user_notification_setting (
  user_id          BIGINT      NOT NULL,

  -- 컬럼 이름이 곧 FE 계약 키다(2026-08-01 확정).
  -- low_water_refill 만 센서명이 아니라 액추에이터명(자동 보충)인데,
  -- FE 화면 라벨("저수위 자동 보충 알림")과 맞춘 것이라 그대로 둔다.
  -- 서버에서는 PushType.WATER_LEVEL 하나에 대응하고, 그 안에 센서 두 개가
  -- 접혀 있다 — WATER_LEVEL(어항 수위) + FRESHWATER_LEVEL(보충통 잔량).
  low_water_refill BOOLEAN     NOT NULL DEFAULT TRUE,
  temperature      BOOLEAN     NOT NULL DEFAULT TRUE,
  salinity         BOOLEAN     NOT NULL DEFAULT TRUE,
  ph               BOOLEAN     NOT NULL DEFAULT TRUE,
  ammonia          BOOLEAN     NOT NULL DEFAULT TRUE,
  feeding          BOOLEAN     NOT NULL DEFAULT TRUE,

  -- 아직 이 값으로 발송되는 알림이 없다. AI 활동량이 계속 0 이라 판정이 성립하지 않는다.
  -- 자리를 만들어 두면 S15P11E205-194 가 살아나는 날 배선 없이 그대로 동작한다.
  behavior         BOOLEAN     NOT NULL DEFAULT TRUE,

  -- 기기가 신고한 시각을 쓰지 않는다. Pico 가 한국 시각을 UTC 라벨로 보내서 +9시간 미래다.
  -- 이 테이블의 두 시각은 전부 서버가 찍는다.
  created_at       DATETIME(3) NOT NULL,
  updated_at       DATETIME(3) NOT NULL,

  -- 사용자당 한 행뿐이라 user_id 가 곧 PK 다. 발송 경로의 조인이 PK 룩업이 되어
  -- 별도 인덱스가 필요 없다(5초 주기로 도는 경로다).
  PRIMARY KEY (user_id),
  CONSTRAINT fk_notification_setting_user
    FOREIGN KEY (user_id) REFERENCES `user`(user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 기존 사용자에 대한 백필을 하지 않는다.
--
-- 발송 필터와 조회 API 가 둘 다 "행이 없으면 전부 켜진 것" 으로 읽기 때문에(fail-open)
-- 행이 없어도 정상 동작한다. 반대로 백필을 하면 같은 날 도는 -189·-228 마이그레이션과
-- 같은 트랜잭션에서 user 테이블을 훑게 되어 경합할 여지만 생긴다.
