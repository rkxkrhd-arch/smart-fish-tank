-- =====================================================================
-- V3 — 어종 도감(marine_species) 기준 데이터 시드 (S15P11E205-122)
--
-- 출처: OATA (Ornamental Aquatic Trade Association) 해수어 케어시트
--       https://ornamentalfish.org/what-we-do/advice-information/care-sheets/caresheets-marine-fish/
--       17개 어종 그룹 / 35개 합사 항목. scope = HOME_MARINE_AQUARIUM
--
-- 변환 규칙 (원본 → 우리 스키마)
--   1) 수질: OATA는 전 그룹에 동일한 공통 기준(MARINE_GENERAL)을 제시한다.
--      종별 최적값이 아니라 해수어항 일반 기준이므로 모든 행이 같은 값을 갖는다.
--        temperature 24.0~26.0 C, pH 7.9~8.3
--   2) 염도: 원본은 비중(SG) 1.020~1.025.
--      salinity_min/max 가 DECIMAL(5,2) 라 SG의 3번째 소수점을 담을 수 없어
--      ppt 로 환산해 저장한다 (25C 기준: SG 1.020 = 26.60 ppt, 1.025 = 33.20 ppt).
--      ※ 팀 내 염도 단위 표기는 ppt 로 통일 필요 (요구사항 FE-FR-012 는 SG/ppt 모두 허용).
--   3) 공격성: 원본 6단계 → 스키마 3단계 매핑. 원본 등급은 care_note 앞부분에 보존한다.
--        VERY_LOW, LOW        -> PEACEFUL
--        MODERATE             -> SEMI_AGGRESSIVE
--        MODERATE_TO_HIGH     -> AGGRESSIVE   (사육 조언은 안전한 쪽으로 기울인다)
--        HIGH                 -> AGGRESSIVE
--        VARIABLE             -> NULL         (래스 일반 — 종차가 커서 단일 등급 불가)
--   4) reef_safe: 원본이 명시적으로 false 인 항목만 채우고 나머지는 NULL.
--      OATA 시트는 대부분 reef safe 여부를 단정하지 않는다.
--   5) min_tank_liter / diet / care_level: 원본에 없어 NULL.
--      특히 최소 수조 용량은 원본 caveat 에 "by design" 으로 명시된 누락이다.
--      합사 위험도(FE-FR-016) 판정의 핵심 조건이므로 별도 Task 로 보강해야 한다.
--   6) 학명: 항목에 학명이 없으면 소속 그룹의 학명을 사용하고, 그것도 없으면 NULL.
--
-- 주의: 이 데이터는 그룹/유형 단위이며 개별 종(species) 단위가 아니다.
--       "클라운피시 (일반)" 처럼 사육 조언 묶음으로 읽어야 한다.
-- =====================================================================

-- S15P11E205-105 의 SpeciesSeeder 가 심었던 개발 확인용 임시 3종 제거.
-- 사육 생물이 참조 중이면 FK 위반이 나므로, 참조되지 않은 행만 지운다.
DELETE FROM marine_species
WHERE common_name IN ('흰동가리', '블루탱', '쏠배감펭')
  AND species_id NOT IN (SELECT species_id FROM tank_livestock);

INSERT INTO marine_species
    (common_name, scientific_name, min_tank_liter,
     temp_min, temp_max, ph_min, ph_max, salinity_min, salinity_max,
     aggression, diet, reef_safe, care_level, care_note, created_at)
VALUES
-- ── 클라운피시 ────────────────────────────────────────────────────
('클라운피시 (일반)', 'Amphiprion spp.', NULL,
 24.00, 26.00, 7.90, 8.30, 26.60, 33.20,
 'SEMI_AGGRESSIVE', NULL, NULL, NULL,
 '[OATA:MODERATE] 영역성 있음. 수조 내 특정 구역을 영역화하며 번식 시 방어가 강해진다. 영역 확보 공간 필요. 페어 내에서 암컷이 우위이며 수컷을 괴롭히므로 부상 여부 관찰 필요. 주의: 소심한 종, 쉽게 위축되는 종.',
 UTC_TIMESTAMP(3)),

('커먼 / 퍼큘라 클라운', 'Amphiprion spp.', NULL,
 24.00, 26.00, 7.90, 8.30, 26.60, 33.20,
 'PEACEFUL', NULL, NULL, NULL,
 '[OATA:LOW] 대형 클라운피시 종보다 공격성이 낮다. 영역성 있음. 주의: 소심한 종, 쉽게 위축되는 종.',
 UTC_TIMESTAMP(3)),

-- ── 크로미스 · 자리돔 ─────────────────────────────────────────────
('크로미스', 'Chromis spp.', NULL,
 24.00, 26.00, 7.90, 8.30, 26.60, 33.20,
 'PEACEFUL', NULL, NULL, NULL,
 '[OATA:LOW] 동종 간 다툼이 있을 수 있으나 전반적으로 온순하다. 합사 가능: 비교적 온순한 종 전반.',
 UTC_TIMESTAMP(3)),

('온순한 자리돔 (탈봇, 옐로테일 블루)', 'Chrysiptera talboti, Chrysiptera parasema', NULL,
 24.00, 26.00, 7.90, 8.30, 26.60, 33.20,
 'PEACEFUL', NULL, NULL, NULL,
 '[OATA:LOW] 합사 가능: 튼튼한(hardy) 종과의 커뮤니티 수조.',
 UTC_TIMESTAMP(3)),

('공격적 자리돔 (도미노, 험벅)', NULL, NULL,
 24.00, 26.00, 7.90, 8.30, 26.60, 33.20,
 'AGGRESSIVE', NULL, NULL, NULL,
 '[OATA:HIGH] 크게 성장하며 다른 어종을 공격한다. 훨씬 강한 종과만 합사. 합사 가능: 대형 엔젤피시, 트리거피시, 복어. 주의: 온순한 종 전반.',
 UTC_TIMESTAMP(3)),

-- ── 배슬렛 · 도티백 ───────────────────────────────────────────────
('배슬렛 · 도티백 (일반)', NULL, NULL,
 24.00, 26.00, 7.90, 8.30, 26.60, 33.20,
 'AGGRESSIVE', NULL, NULL, NULL,
 '[OATA:MODERATE_TO_HIGH] 영역성 강함. 수조당 1마리 권장(대형 수조 + 시야 차단물 다수인 경우만 2마리 이상 시도). 다른 종을 먼저 입식한 뒤 마지막에 넣어 영역성 억제. 소형 무척추 포식. 합사 가능: 엔젤피시, 탱, 자리돔. 주의: 카디널피시, 파이프피시, 소형 고비, 입에 들어가는 소형 무척추.',
 UTC_TIMESTAMP(3)),

('오키드 도티백 · 로열 그라마', NULL, NULL,
 24.00, 26.00, 7.90, 8.30, 26.60, 33.20,
 'SEMI_AGGRESSIVE', NULL, NULL, NULL,
 '[OATA:MODERATE] 동류 중 비교적 사교적. 영역성 있어 수조당 1마리, 마지막에 입식. 합사 가능: 엔젤피시, 탱, 자리돔. 주의: 카디널피시, 파이프피시, 소형 고비, 소형 무척추.',
 UTC_TIMESTAMP(3)),

-- ── 블레니 ────────────────────────────────────────────────────────
('블레니 (일반)', NULL, NULL,
 24.00, 26.00, 7.90, 8.30, 26.60, 33.20,
 'PEACEFUL', NULL, NULL, NULL,
 '[OATA:LOW] 블레니는 1종만 유지(대형 수조 + 시야 차단물 다수면 예외). 유사 외형의 저층 어종에게 영역성을 보인다. 급이가 부족하면 산호나 조개를 쪼을 수 있다. 합사 가능: 대부분의 어종. 주의: 파이어피시, 쉬림프 고비, 외형이 유사한 저층 어종.',
 UTC_TIMESTAMP(3)),

('알지 블레니', NULL, NULL,
 24.00, 26.00, 7.90, 8.30, 26.60, 33.20,
 'SEMI_AGGRESSIVE', NULL, NULL, NULL,
 '[OATA:MODERATE] 성장하면서 영역성이 상당히 강해진다. 1종만 유지. 산호를 쪼을 수 있다. 주의: 소심한 종.',
 UTC_TIMESTAMP(3)),

-- ── 드래고넷 ──────────────────────────────────────────────────────
('드래고넷', NULL, NULL,
 24.00, 26.00, 7.90, 8.30, 26.60, 33.20,
 'PEACEFUL', NULL, NULL, NULL,
 '[OATA:LOW] 소심하고 급이에 취약. 활발한 종은 급이를 방해해 아사 위험. 암수 페어는 충분히 큰 수조에서만 가능하고 수컷 2마리는 함께 두지 말 것. 합사 가능: 소형 고비, 파이어피시, 카디널피시, 차분한 종. 주의: 활발한 종, 생먹이를 두고 경쟁하는 종(일부 래스).',
 UTC_TIMESTAMP(3)),

-- ── 고비 ──────────────────────────────────────────────────────────
('고비 (일반)', NULL, NULL,
 24.00, 26.00, 7.90, 8.30, 26.60, 33.20,
 'PEACEFUL', NULL, NULL, NULL,
 '[OATA:LOW] 합사 가능: 대부분의 어종. 무척추 안전성은 종에 따라 다르다.',
 UTC_TIMESTAMP(3)),

('옐로 고비 등 소형종', NULL, NULL,
 24.00, 26.00, 7.90, 8.30, 26.60, 33.20,
 'PEACEFUL', NULL, NULL, NULL,
 '[OATA:LOW] 체구가 작아 포식 대상이 된다. 합사 가능: 온순한 종. 주의: 포식성 어종 전반.',
 UTC_TIMESTAMP(3)),

('하이핀 클라운 고비', 'Stonogobiops yasha', NULL,
 24.00, 26.00, 7.90, 8.30, 26.60, 33.20,
 'PEACEFUL', NULL, NULL, NULL,
 '[OATA:LOW] 소심해서 활발한 수조에서는 적응하지 못한다. 합사 가능: 차분한 종. 주의: 시끄럽고 활발한 종.',
 UTC_TIMESTAMP(3)),

('옐로 왓치맨 고비 등 대형종', NULL, NULL,
 24.00, 26.00, 7.90, 8.30, 26.60, 33.20,
 'PEACEFUL', NULL, NULL, NULL,
 '[OATA:LOW] 자신감 있는 편이라 다소 활발한 어종까지 합사 가능. 입에 들어가는 새우류는 포식할 수 있다.',
 UTC_TIMESTAMP(3)),

('모래 체질 고비 (sand-sifting)', NULL, NULL,
 24.00, 26.00, 7.90, 8.30, 26.60, 33.20,
 'PEACEFUL', NULL, NULL, NULL,
 '[OATA:LOW] 모래를 체질하며 원치 않는 곳에 모래를 쌓는다. 저층에 있는 산호와 합사 시 주의.',
 UTC_TIMESTAMP(3)),

-- ── 다트피시 · 조피시 ─────────────────────────────────────────────
('조피시', NULL, NULL,
 24.00, 26.00, 7.90, 8.30, 26.60, 33.20,
 'PEACEFUL', NULL, NULL, NULL,
 '[OATA:LOW] 깊은 모래층이 필요해 전용 수조 구성을 택하는 경우가 많다. 소형 새우에게는 위협이 된다. 합사 가능: 온순한 어종. 주의: 활발하고 거친 종.',
 UTC_TIMESTAMP(3)),

('다트피시', NULL, NULL,
 24.00, 26.00, 7.90, 8.30, 26.60, 33.20,
 'PEACEFUL', NULL, NULL, NULL,
 '[OATA:LOW] 활발한 동거어가 있으면 쉽게 위축되어 나오지 않고 급이에 실패한다. 합사 가능: 카디널피시, 소형 고비. 주의: 시끄럽고 활발한 종.',
 UTC_TIMESTAMP(3)),

-- ── 래스 ──────────────────────────────────────────────────────────
('래스 (일반)', NULL, NULL,
 24.00, 26.00, 7.90, 8.30, 26.60, 33.20,
 NULL, NULL, NULL, NULL,
 '[OATA:VARIABLE] 종에 따라 성격 차이가 매우 크다. 일부는 새우/게/fan worm 을 먹거나 산호를 쪼으므로, 무척추가 있는 수조라면 해당 종의 reef safe 여부를 반드시 확인해야 한다.',
 UTC_TIMESTAMP(3)),

('옐로 래스', 'Halichoeres chrysus', NULL,
 24.00, 26.00, 7.90, 8.30, 26.60, 33.20,
 'PEACEFUL', NULL, NULL, NULL,
 '[OATA:LOW] 소형으로 유지되며 비교적 온순하다. 합사 가능: 카디널피시, 다트피시, 소심한 종.',
 UTC_TIMESTAMP(3)),

('드래곤 래스', 'Novaculichthys taeniourus', NULL,
 24.00, 26.00, 7.90, 8.30, 26.60, 33.20,
 'AGGRESSIVE', NULL, NULL, NULL,
 '[OATA:HIGH] 크게 성장하며 다른 종에게 공격적일 수 있다. 합사 가능: 복어, 트리거피시. 주의: 온순한 종 전반, 소심한 종.',
 UTC_TIMESTAMP(3)),

-- ── 버터플라이피시 ────────────────────────────────────────────────
('버터플라이피시 (일반)', NULL, NULL,
 24.00, 26.00, 7.90, 8.30, 26.60, 33.20,
 'SEMI_AGGRESSIVE', NULL, NULL, NULL,
 '[OATA:MODERATE] 외형이 너무 비슷하지 않으면 버터플라이 종간 혼영 가능. 일부 종은 새우/게/fan worm/산호 등 무척추를 포식한다. 합사 가능: 엔젤피시, 탱, 자리돔. 주의: 지나치게 활발하거나 공격적인 종.',
 UTC_TIMESTAMP(3)),

('애디스 버터플라이', 'Chaetodon semilarvatus', NULL,
 24.00, 26.00, 7.90, 8.30, 26.60, 33.20,
 'SEMI_AGGRESSIVE', NULL, NULL, NULL,
 '[OATA:MODERATE] 소그룹 사육이 가능한 종. 산호를 쪼을 수 있다. 합사 가능: 엔젤피시, 탱, 자리돔. 주의: 지나치게 활발하거나 공격적인 종.',
 UTC_TIMESTAMP(3)),

('코퍼밴드 · 옐로 롱노즈 버터플라이', NULL, NULL,
 24.00, 26.00, 7.90, 8.30, 26.60, 33.20,
 'PEACEFUL', NULL, NULL, NULL,
 '[OATA:LOW] 차분한 편이라 덜 활발한 수조에 합사 가능. 산호를 쪼을 수 있다. 주의: 시끄럽고 활발한 종.',
 UTC_TIMESTAMP(3)),

-- ── 탱 · 래빗피시 ─────────────────────────────────────────────────
('탱 · 래빗피시', NULL, NULL,
 24.00, 26.00, 7.90, 8.30, 26.60, 33.20,
 'SEMI_AGGRESSIVE', NULL, NULL, NULL,
 '[OATA:MODERATE] 활발하고 영역성 있음. 외형이 너무 비슷하지 않으면 혼영 가능. 체형이 유사한 탱끼리는 동시에, 입식 후반부에 넣어야 한다. 나중에 추가된 개체를 괴롭힐 수 있다. 합사 가능: 엔젤피시, 자리돔, 일부 버터플라이피시. 주의: 소심한 종 전반.',
 UTC_TIMESTAMP(3)),

-- ── 드워프 엔젤피시 ───────────────────────────────────────────────
('드워프 엔젤피시', NULL, NULL,
 24.00, 26.00, 7.90, 8.30, 26.60, 33.20,
 'SEMI_AGGRESSIVE', NULL, NULL, NULL,
 '[OATA:MODERATE] 대형 근연종보다 온순해 비교적 조용한 커뮤니티에 합사 가능. 매우 크고 시야 차단물이 많은 수조가 아니면 1마리만. 영역성이 생기므로 마지막에 입식. 산호나 조개를 쪼을 수 있다. 합사 가능: 클라운피시, 온순한 자리돔, 소형 배슬렛. 주의: 동종, 외형이 유사한 종.',
 UTC_TIMESTAMP(3)),

-- ── 엔젤피시 (대형) ───────────────────────────────────────────────
('엔젤피시 (일반)', NULL, NULL,
 24.00, 26.00, 7.90, 8.30, 26.60, 33.20,
 'AGGRESSIVE', NULL, NULL, NULL,
 '[OATA:MODERATE_TO_HIGH] 대부분 동종을 용인하지 않는다. 외형이 너무 비슷하지 않고 각자 영역 공간이 충분하면 엔젤 종간 혼영 가능. 활발하므로 소심한 종과 합사 금지. 새우/게/fan worm/산호 등을 포식할 수 있다. 합사 가능: 버터플라이피시, 탱, 자리돔. 주의: 소심한 종 전반.',
 UTC_TIMESTAMP(3)),

('Genicanthus 속 엔젤피시', 'Genicanthus spp.', NULL,
 24.00, 26.00, 7.90, 8.30, 26.60, 33.20,
 'PEACEFUL', NULL, NULL, NULL,
 '[OATA:LOW] 사교적인 편이라 비교적 차분한 수조에 합사 가능. 일부 종은 암수 페어 가능. 무척추 포식 위험 있음.',
 UTC_TIMESTAMP(3)),

-- ── 해마 · 파이프피시 ─────────────────────────────────────────────
('해마 · 파이프피시', NULL, NULL,
 24.00, 26.00, 7.90, 8.30, 26.60, 33.20,
 'PEACEFUL', NULL, NULL, NULL,
 '[OATA:VERY_LOW] 경쟁적으로 먹지 않고 소심해서 합사 가능한 종이 매우 적다. 전용 수조 구성 권장. 새우/소라게/고둥은 잔여 먹이를 치우는 클린업 크루로 유익하다. 해마는 자극성 산호나 아네모네를 붙잡으려 하므로 함께 두지 말 것. 합사 가능: 소형 소심한 고비, 파이어피시, 카디널피시. 주의: 대부분의 어종.',
 UTC_TIMESTAMP(3)),

-- ── 트리거피시 ────────────────────────────────────────────────────
('트리거피시 (일반)', NULL, NULL,
 24.00, 26.00, 7.90, 8.30, 26.60, 33.20,
 'AGGRESSIVE', NULL, FALSE, NULL,
 '[OATA:HIGH] 동종에게 공격적이라 원칙적으로 수조당 1마리. 고둥/새우/성게/fan worm 등 다수의 무척추와 소형 어류를 사냥한다. 합사 가능: 대형 복어, 모레이(곰치), 대형 래스. 주의: 입에 들어가는 모든 어종, 소형 무척추.',
 UTC_TIMESTAMP(3)),

('Xanthichthys 속 트리거피시', 'Xanthichthys spp.', NULL,
 24.00, 26.00, 7.90, 8.30, 26.60, 33.20,
 'AGGRESSIVE', NULL, NULL, NULL,
 '[OATA:HIGH] 다른 트리거보다 무척추와의 호환성이 높고 리프 수조 입식 성공 사례가 보고된다. 수조당 1마리. 합사 가능: 대형 복어, 모레이(곰치), 대형 래스. 주의: 입에 들어가는 모든 어종.',
 UTC_TIMESTAMP(3)),

-- ── 그루퍼 · 모레이(곰치) ─────────────────────────────────────────
('그루퍼', NULL, NULL,
 24.00, 26.00, 7.90, 8.30, 26.60, 33.20,
 'AGGRESSIVE', NULL, FALSE, NULL,
 '[OATA:HIGH] 외형이 유사한 종에게 공격적이므로 수조당 1마리. 산호 자체는 먹지 않으나 산호와 함께 기르는 무척추를 먹으려 하므로 reef safe 로 보지 않는다. 합사 가능: 대형 엔젤, 탱, 트리거피시, 복어. 주의: 입에 들어가는 모든 어종.',
 UTC_TIMESTAMP(3)),

('모레이 (곰치)', NULL, NULL,
 24.00, 26.00, 7.90, 8.30, 26.60, 33.20,
 'AGGRESSIVE', NULL, FALSE, NULL,
 '[OATA:HIGH] 은신처가 충분하면 일부 종은 혼영이 가능할 수 있다. 산호 자체는 먹지 않으나 reef safe 로 보지 않는다. 합사 가능: 대형 엔젤, 탱, 트리거피시, 복어. 주의: 입에 들어가는 모든 어종.',
 UTC_TIMESTAMP(3)),

-- ── 라이온피시 · 스콜피온피시 ─────────────────────────────────────
('라이온피시 · 스콜피온피시', NULL, NULL,
 24.00, 26.00, 7.90, 8.30, 26.60, 33.20,
 'AGGRESSIVE', NULL, FALSE, NULL,
 '[OATA:HIGH] 대형 어종 커뮤니티에 대부분 합사 가능하나 공격성/포식 가능성을 반드시 고려. 입에 들어가는 크기는 예상보다 크다. 포식성 때문에 reef safe 로 인정되는 종이 없다. 합사 가능: 트리거피시, 곰치류, 대형 엔젤피시. 주의: 입에 들어가는 모든 어종, 새우, 게, 소형 무척추.',
 UTC_TIMESTAMP(3)),

-- ── 복어 · 박스피시 ───────────────────────────────────────────────
('소형 복어 · 소형 박스피시', NULL, NULL,
 24.00, 26.00, 7.90, 8.30, 26.60, 33.20,
 'PEACEFUL', NULL, FALSE, NULL,
 '[OATA:LOW] 소심할 수 있어 거친 동거어나 포식 위험이 있는 종과 함께 두지 말 것. 산호를 쪼을 수 있다. 합사 가능: 온순한 종. 주의: 시끄럽고 활발한 동거어, 포식 가능성이 있는 종.',
 UTC_TIMESTAMP(3)),

('대형 복어 · 대형 박스피시', NULL, NULL,
 24.00, 26.00, 7.90, 8.30, 26.60, 33.20,
 'AGGRESSIVE', NULL, FALSE, NULL,
 '[OATA:HIGH] 매우 활발하므로 차분한 종과 합사 금지. 포식성 때문에 reef safe 로 인정되는 종이 없다. 일부 종은 경산호나 조개를 쪼기도 한다. 합사 가능: 트리거피시, 곰치류, 대형 엔젤피시. 주의: 입에 들어가는 모든 어종, 차분한 종, 새우, 게.',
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
