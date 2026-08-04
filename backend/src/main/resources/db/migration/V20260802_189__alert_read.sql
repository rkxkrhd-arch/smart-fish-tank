-- =====================================================================
-- V20260802_189 — 알림 읽음 상태 테이블 (S15P11E205-189)
--
-- 파일명은 V<날짜>_<티켓번호>__설명 규칙이다(2026-08-02 관제탑 통일).
-- 뒤 번호가 순번이 아니라 "189" 인 것은 티켓 번호이기 때문이다 —
-- 여덟 세션이 동시에 도는데 순번(_1, _2)은 서로 무엇을 썼는지 알 방법이 없어 반드시 겹친다.
-- 티켓 번호는 세상에 하나뿐이라 겹치지 않는다.
-- Flyway 는 out-of-order 가 켜져 있어(application.yml) 번호 순서 자체는 문제가 아니다.
--
-- 이 파일은 "더하기" 만 한다(CREATE TABLE). 기존 테이블을 건드리지 않으므로
-- 다른 브랜치와 충돌할 여지가 없다 — 특히 alert 테이블은 -186 이 방금 ALTER 했고
-- 같은 테이블을 두 브랜치가 동시에 고치지 않는다는 규칙이 있다.
-- =====================================================================


-- ---------------------------------------------------------------------
-- 읽음은 왜 alert.acknowledged_by 가 아닌가
--
-- ① 컬럼이 하나뿐이다. 한 어항을 여러 사람이 보는데 거기 담으면 사용자 한 명만 기록되고,
--    A 가 읽으면 B 도 읽은 것이 된다. 알림은 tank_member 전원에게 발송되므로
--    (AlertNotifier.notifyTankMembers) 읽음도 사람마다 따로여야 앞뒤가 맞는다.
--
-- ② 뜻이 다르다. 확인처리(acknowledged)는 경보에 "대응했다" 는 운영 상태이고,
--    읽음은 화면에서 "봤다" 는 UI 상태다. 한 자리에 두 뜻을 담으면 나중에 반드시 꼬인다.
--    운영자가 대응한 것과 사용자가 알림을 넘겨본 것을 구별할 수 없게 된다.
--
-- FE 는 read 불리언만 받으면 되고 어디에 담는지는 우리 재량이라고 명시했다(2026-08-01).
--
-- ⚠️ alert.status 는 이제 읽음 축이 아니다. 전부 OPEN 으로만 INSERT 되고 아무도 바꾸지 않는다.
--    idx_alert_tank_status (tank_id, status) 가 있어 그럴듯해 보이지만
--    WHERE status='OPEN' 으로 안 읽은 개수를 세면 모든 알림이 안 읽음으로 나온다.
--    AlertStatus 자바독에 같은 경고를 적어 두었다.
-- ---------------------------------------------------------------------
CREATE TABLE alert_read (
  user_id  BIGINT      NOT NULL COMMENT '읽은 사람',
  alert_id BIGINT      NOT NULL COMMENT '읽은 알림',
  read_at  DATETIME(3) NOT NULL COMMENT '읽은 시각(UTC). 서버가 찍는다',

  -- PK 를 (user_id, alert_id) 순서로 잡는다. 이 순서라야 "내가 읽은 것" 조회가
  -- PK 프리픽스를 그대로 탄다. 읽음 판정은 언제나 사용자를 먼저 좁힌다.
  PRIMARY KEY (user_id, alert_id),

  -- FK 는 인덱스를 요구하는데 복합 PK 의 두 번째 컬럼은 프리픽스가 아니라 쓸 수 없다.
  -- 명시하지 않으면 InnoDB 가 알아서 만들고 이름을 우리가 통제하지 못한다.
  KEY idx_alert_read_alert (alert_id),

  CONSTRAINT fk_alert_read_user  FOREIGN KEY (user_id)  REFERENCES `user`(user_id),
  CONSTRAINT fk_alert_read_alert FOREIGN KEY (alert_id) REFERENCES alert(alert_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='알림 읽음 상태. 사용자×알림 하나당 한 행';
