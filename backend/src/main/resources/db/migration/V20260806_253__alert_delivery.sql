-- =====================================================================
-- V20260806_253 — 알림 배달 테이블 (S15P11E205-253)
--
-- 파일명은 V<날짜>_<티켓번호>__설명 규칙이다(2026-08-02 관제탑 통일).
-- 뒤 번호가 순번이 아니라 티켓 번호인 이유는 V20260802_189 에 적어 두었다 —
-- 여러 세션이 동시에 도는데 순번(_1, _2)은 반드시 겹친다.
--
-- 이 파일은 "더하기" 만 한다(CREATE TABLE). 기존 테이블을 건드리지 않으므로
-- 동시에 도는 다른 브랜치와 충돌할 여지가 없다.
-- =====================================================================


-- ---------------------------------------------------------------------
-- 🔴 왜 alert 행을 사람 수만큼 만들지 않는가
--
-- "사용자별로 알림을 저장하자" 를 alert 행 복제로 구현하면 두 곳이 무너진다.
--
--   ai_report.alert_id   UNIQUE FK → alert(alert_id)          V1__init.sql
--   JudgeState.alertId   Redis. 지속 알림 푸시가 재사용        AlertPipeline.continuedAlert
--
-- AlertPipeline.continuedAlert 는 alert 행을 만들지 않고 직전 전이의 id 를 꺼내
-- 푸시에 다시 쓴다. 사용자별로 N개가 되면 어느 id 를 남길지 정할 수 없고,
-- 푸시를 탭했을 때 열 상세도 정해지지 않는다.
--
-- 그래서 사건은 하나(alert), 배달은 여럿(alert_delivery)이다.
--
--
-- 새 개념이 아니다 — alert_read(V20260802_189)·alert_hidden(V20260803_244)이
-- 이미 (user_id, alert_id) PK 였다. 그 둘을 합치고 "지연 생성 → 즉시 생성" 으로 바꾼 것이다.
--
--   옛 설계  행의 존재가 곧 사건이었다("읽음 행이 있다" = 읽었다)
--   이 설계  행은 배달을 뜻하고, 두 시각은 그 행의 속성이다
--
-- 그래서 한 테이블에 두어도 섞이지 않는다. alert_hidden 이 "읽음과 숨김을 한 테이블에
-- 담지 마라" 고 적은 것과 모순되지 않는다 — 거기서 문제였던 것은 읽음 행의 존재가
-- 집계에 끼어드는 것이었고, 여기서는 존재가 배달을 뜻할 뿐 읽음은 read_at 이 말한다.
-- "안 읽고 지운 알림" 도 read_at IS NULL AND hidden_at IS NOT NULL 로 그대로 구분된다.
--
--
-- 이 테이블이 푸는 문제 둘 (2026-08-04 EC2 실측)
--
--   ① 알림 설정을 꺼도 목록·배지에 쌓인다
--      설정을 소비하는 곳이 푸시 발송 한 군데뿐이었다
--      (PushTokenRepository.findFcmTokensByTankIdAndPushType).
--      AlertQueryRepository 의 user_notification_setting 참조는 0건이었다.
--
--   ② 신규 가입자에게 가입 전 알림이 전부 보인다
--      온보딩이 모든 사용자를 센서 어항 구성원으로 넣는다(OnboardingService.create).
--      tank 1 에 구성원 10명 · 알림 101건 → 첫 실행에 안 읽은 알림 101건.
--
-- 배달 행이 발생 시점에 생기므로 ②는 저절로 풀린다. 그 시점에 없던 사람에게는
-- 행이 만들어지지 않는다.
-- ---------------------------------------------------------------------
CREATE TABLE alert_delivery (
  user_id   BIGINT      NOT NULL COMMENT '받는 사람',
  alert_id  BIGINT      NOT NULL COMMENT '받은 알림',
  read_at   DATETIME(3) NULL     COMMENT '읽은 시각(UTC). NULL 이면 안 읽음',
  hidden_at DATETIME(3) NULL     COMMENT '숨긴 시각(UTC). NULL 이면 보인다',

  -- 조회가 언제나 사용자를 먼저 좁힌다. alert_read·alert_hidden 과 같은 순서다 —
  -- 이 순서라야 "내 알림함" 조회가 PK 프리픽스를 그대로 탄다.
  PRIMARY KEY (user_id, alert_id),

  -- FK 는 인덱스를 요구하는데 복합 PK 의 두 번째 컬럼은 프리픽스가 아니라 쓸 수 없다.
  -- 명시하지 않으면 InnoDB 가 알아서 만들고 이름을 우리가 통제하지 못한다.
  -- 푸시 대상 조회(PushTokenRepository.findFcmTokensByAlertId)가 이 인덱스를 탄다.
  KEY idx_delivery_alert (alert_id),

  CONSTRAINT fk_delivery_user  FOREIGN KEY (user_id)  REFERENCES `user`(user_id),
  CONSTRAINT fk_delivery_alert FOREIGN KEY (alert_id) REFERENCES alert(alert_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='알림 배달. 사용자×알림 하나당 한 행';


-- ---------------------------------------------------------------------
-- 🔴 백필하지 않는다 (2026-08-04 사용자 결정)
--
-- INSERT ... SELECT tm.user_id, a.alert_id FROM tank_member ... 를 여기 넣지 않는다.
--
--   기존 101건은 전부 팀의 알림 파이프라인 테스트 데이터다(관제탑 확인)
--   백필하면 문제 ②(가입 전 알림)가 기존 사용자에게 그대로 남는다
--   지금이 초기화할 유일한 기회다 — 시연 전이다
--
-- ⚠️ 그 결과 배포 직후 전원의 알림함이 0건으로 보인다. 의도된 것이고 FE 에 공지한다.
--    "알림이 사라졌다" 는 신고가 오면 이 주석이 답이다.
-- ---------------------------------------------------------------------


-- ---------------------------------------------------------------------
-- 🔴 alert_read · alert_hidden 을 DROP 하지 않는다
--
-- 배포가 실패해 옛 앱이 되살아나면 없는 테이블을 찾다 터진다.
-- V20260805_249 가 auto_control_ph 에 쓴 것과 같은 원칙이다.
--
-- 이제 두 테이블에 새 행을 쓰는 코드는 없다(AlertQueryRepository 가 전부
-- alert_delivery 로 옮겨갔다). 안정화 뒤 후속 티켓에서 DROP 한다.
-- ---------------------------------------------------------------------
