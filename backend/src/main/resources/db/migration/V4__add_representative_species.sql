-- =====================================================================
-- V4 — 대표 어종 개별 항목 추가 (S15P11E205-122)
--
-- 배경
--   V3 의 OATA 데이터는 "그룹/유형" 단위다 (예: "클라운피시 (일반)", "탱 · 래빗피시").
--   이 프로젝트의 주요 대상 생물은 흰동가리이므로(요구사항 명세서 5행),
--   흰동가리와 대표 합사 후보인 블루탱은 개별 종으로 별도 관리한다.
--
-- 값의 출처 구분 — care_note 앞부분에 태그로 표기한다
--   [OATA]  V3 와 동일한 OATA 케어시트 기준값
--             · 수온 24~26 C, pH 7.9~8.3, 염도 26.60~33.20 ppt (SG 1.020~1.025 환산)
--             · 공격성 등급
--   [보강]  OATA 에 없어 일반적인 사육 기준으로 채운 값
--             · min_tank_liter, diet, care_level, reef_safe
--             ⚠️ 검증된 공식 수치가 아니다. 합사 위험도(FE-FR-016) 판정에 쓰이므로
--                도메인 확인 후 확정할 것. 특히 최소 수조 용량은 출처별 편차가 크다.
-- =====================================================================

INSERT INTO marine_species
    (common_name, scientific_name, min_tank_liter,
     temp_min, temp_max, ph_min, ph_max, salinity_min, salinity_max,
     aggression, diet, reef_safe, care_level, care_note, created_at)
VALUES

-- 흰동가리 — OATA 그룹 "커먼 / 퍼큘라 클라운"(aggression LOW) 기준
('흰동가리', 'Amphiprion ocellaris', 40,
 24.00, 26.00, 7.90, 8.30, 26.60, 33.20,
 'PEACEFUL', 'OMNIVORE', TRUE, 'EASY',
 '[OATA:LOW] 대형 클라운피시 종보다 공격성이 낮다. 수조 내 특정 구역을 영역화하므로 영역 확보 공간이 필요하다. 페어 내에서 암컷이 우위이며 수컷을 괴롭히므로 부상 여부 관찰이 필요하다. 주의: 소심한 종, 쉽게 위축되는 종. [보강] 최소 40L, 잡식, 산호 안전, 입문종. 말미잘과 공생한다. 최소 용량은 단독 기준이며 페어는 70L 이상 권장.',
 UTC_TIMESTAMP(3)),

-- 블루탱 — OATA 그룹 "탱 · 래빗피시"(aggression MODERATE) 기준
('블루탱', 'Paracanthurus hepatus', 380,
 24.00, 26.00, 7.90, 8.30, 26.60, 33.20,
 'SEMI_AGGRESSIVE', 'HERBIVORE', TRUE, 'MEDIUM',
 '[OATA:MODERATE] 활발하고 영역성이 있다. 외형이 너무 비슷하지 않으면 혼영 가능. 체형이 유사한 탱끼리는 동시에, 입식 후반부에 넣어야 한다. 나중에 추가된 개체를 괴롭힐 수 있다. 합사 가능: 엔젤피시, 자리돔, 일부 버터플라이피시. 주의: 소심한 종 전반. [보강] 최소 380L, 초식, 산호 안전, 중급. 넓은 유영 공간이 필요하고 백점병에 취약하다. 최소 용량은 출처별 편차가 크다(284~680L).',
 UTC_TIMESTAMP(3))

ON DUPLICATE KEY UPDATE
    scientific_name = VALUES(scientific_name),
    min_tank_liter  = VALUES(min_tank_liter),
    temp_min        = VALUES(temp_min),
    temp_max        = VALUES(temp_max),
    ph_min          = VALUES(ph_min),
    ph_max          = VALUES(ph_max),
    salinity_min    = VALUES(salinity_min),
    salinity_max    = VALUES(salinity_max),
    aggression      = VALUES(aggression),
    diet            = VALUES(diet),
    reef_safe       = VALUES(reef_safe),
    care_level      = VALUES(care_level),
    care_note       = VALUES(care_note);
