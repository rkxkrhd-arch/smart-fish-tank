-- =====================================================================
-- V20260803_244 — 알림 숨김(사용자별 삭제) 테이블 (S15P11E205-244)
--
-- 파일명은 V<날짜>_<티켓번호>__설명 규칙이다(2026-08-02 관제탑 통일).
-- 뒤 번호가 순번이 아니라 티켓 번호인 이유는 V20260802_189 에 적어 두었다.
--
-- 이 파일은 "더하기" 만 한다(CREATE TABLE). 기존 테이블을 건드리지 않으므로
-- 동시에 도는 다른 브랜치와 충돌할 여지가 없다 — 특히 alert 테이블은 -240(ai_report)이
-- 보고 있어 ALTER 하지 않는다. out-of-order 가 켜져 있어 번호 순서 자체는 문제가 아니고,
-- 실질 위험은 "같은 테이블을 두 브랜치가 동시에 ALTER" 하나뿐인데 여기 해당하지 않는다.
-- =====================================================================


-- ---------------------------------------------------------------------
-- 🔴 삭제는 왜 DELETE FROM alert 이 아닌가
--
-- ① alert 는 어항 단위인데 읽음(alert_read)은 (alert_id, user_id) 사용자 단위다.
--    한 어항을 여러 사람이 본다(알림도 tank_member 전원에게 나간다 — AlertNotifier).
--    한 명이 지웠다고 가족 전체 알림함에서 사라지면 안 된다.
--    삭제가 읽음과 같은 축이어야 두 기능이 같은 규칙으로 움직인다.
--
-- ② Redis 의 JudgeState.alertId 가 alert 행을 참조한다.
--    AlertPipeline 이 지속 알림 푸시에 그 id 를 재사용한다(notification(tankId, alertId, …)).
--    행이 없어지면 푸시에 매달린 참조가 실려 나가고, 탭하면 상세가 열리지 않는다.
--
-- ③ ai_report.alert_id 가 alert 를 참조한다(-240 이 지금 붙이는 중).
--    물리 삭제하면 FK 가 깨진다.
--
-- 그래서 사용자별 숨김이다. 행은 남고, 보이지 않을 뿐이다.
--
-- ⚠️ alert_read 에 hidden_at 컬럼을 더하는 방식은 쓰지 않았다.
--    읽음과 숨김은 다른 사건이다. 한 테이블에 섞으면 "안 읽고 지운" 알림이
--    읽음 행을 갖게 되어 읽음 집계에 끼어든다. 나중에 "며칠 만에 읽었나" 같은
--    지표를 뽑을 때 지운 건과 읽은 건이 구별되지 않는다.
--    테이블이 갈려 있으면 두 사건을 각자 세고 각자 지울 수 있다.
--
-- 모양은 alert_read 를 그대로 본떴다(V20260802_189). 두 테이블이 같은 축이라
-- 조회 쿼리도 같은 모양의 NOT EXISTS 로 붙는다 — 다르게 생기면 그 자체가 실수 지점이다.
-- ---------------------------------------------------------------------
CREATE TABLE alert_hidden (
  user_id   BIGINT      NOT NULL COMMENT '숨긴 사람',
  alert_id  BIGINT      NOT NULL COMMENT '숨긴 알림',
  hidden_at DATETIME(3) NOT NULL COMMENT '숨긴 시각(UTC). 서버가 찍는다',

  -- PK 를 (user_id, alert_id) 순서로 잡는다. alert_read 와 같은 이유다 —
  -- 숨김 판정은 언제나 사용자를 먼저 좁히므로 이 순서라야 PK 프리픽스를 그대로 탄다.
  PRIMARY KEY (user_id, alert_id),

  -- FK 는 인덱스를 요구하는데 복합 PK 의 두 번째 컬럼은 프리픽스가 아니라 쓸 수 없다.
  -- 명시하지 않으면 InnoDB 가 알아서 만들고 이름을 우리가 통제하지 못한다.
  KEY idx_alert_hidden_alert (alert_id),

  CONSTRAINT fk_alert_hidden_user  FOREIGN KEY (user_id)  REFERENCES `user`(user_id),
  CONSTRAINT fk_alert_hidden_alert FOREIGN KEY (alert_id) REFERENCES alert(alert_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='알림 숨김(사용자별 삭제). 사용자×알림 하나당 한 행';
