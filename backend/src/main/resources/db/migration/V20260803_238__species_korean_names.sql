-- =====================================================================
-- V20260803_238 — 어종 도감 이름 한글화 및 개별 종 분리 (S15P11E205-238)
--
-- 무엇을
--   1) 영어 음차 · 라틴어 표기를 한글 국명으로 바꾼다
--        고비 → 망둑어, 래스 → 놀래기, 엔젤피시 → 청줄돔
--        "Genicanthus 속 엔젤피시" → "제니칸투스 청줄돔"  (화면의 라틴 문자 제거)
--   2) 꾸밈말을 뗀다 — "(일반)", "온순한", "공격적", "등 소형종"
--   3) 가운뎃점으로 묶여 있던 항목을 개별 종으로 나눈다
--        "해마 · 파이프피시" 1행 → "해마" / "실고기" 2행
--
-- 출처
--   OATA 케어시트 데이터셋의 nameKo 필드(표준 국명 우선) + 팀 확정.
--   nameKoOfficial=false 인 항목은 표준 국명이 없어 음차를 유지했다
--   (조피시, 다트피시, 드래곤 래스).
--
-- 바꾸지 않는 것
--   · 크로미스, 탱 · 래빗피시  — 매장 통용명이 더 잘 통해 팀이 유지 결정
--   · 버터플라이 계열          — 표준 국명은 "나비고기" 지만 통용명 유지
--   · 흰동가리, 블루탱 (V4)    — 대표 종
--   · 모든 수치 컬럼           — 수온 · pH · 염도 · 공격성 · reef_safe 손대지 않음
--
-- 🔴 species_id 를 쓰지 않고 common_name 으로 찾는다
--    V3 의 INSERT 는 species_id 를 명시하지 않아 AUTO_INCREMENT 다.
--    같은 어종이 EC2 와 로컬에서 번호가 다르다 (V20260801_1 주석 참고).
--    common_name 에는 UNIQUE 키가 있어 정확히 한 행만 맞는다.
--
-- 🔴 행을 삭제하지 않는다
--    tank_livestock.species_id 가 이 테이블을 참조한다(fk_livestock_species).
--    EC2 는 온보딩(-221)이 돌고 있어 사용자 데이터가 걸려 있을 수 있다.
--    그래서 "나누기" 는 묶음 행을 대표 종으로 UPDATE 하고 나머지를 INSERT 한다.
--
-- 🔴 순서가 중요하다
--    이름을 먼저 바꾸고, 바뀐 이름을 기준으로 새 행을 넣는다.
--    반대로 하면 INSERT ... SELECT 가 원본 행을 찾지 못한다.
-- =====================================================================

-- ---------------------------------------------------------------------
-- 1. 이름 변경 — 29건
-- ---------------------------------------------------------------------
UPDATE marine_species SET common_name = '클라운피시'
 WHERE common_name = '클라운피시 (일반)';

UPDATE marine_species SET common_name = '퍼큘라클라운'
 WHERE common_name = '커먼 / 퍼큘라 클라운';

UPDATE marine_species SET common_name = '탈봇자리돔'
 WHERE common_name = '온순한 자리돔 (탈봇, 옐로테일 블루)';

UPDATE marine_species SET common_name = '도미노자리돔'
 WHERE common_name = '공격적 자리돔 (도미노, 험벅)';

UPDATE marine_species SET common_name = '배슬렛'
 WHERE common_name = '배슬렛 · 도티백 (일반)';

UPDATE marine_species SET common_name = '오키드 도티백'
 WHERE common_name = '오키드 도티백 · 로열 그라마';

UPDATE marine_species SET common_name = '베도라치'
 WHERE common_name = '블레니 (일반)';

UPDATE marine_species SET common_name = '해조 베도라치'
 WHERE common_name = '알지 블레니';

UPDATE marine_species SET common_name = '돛양태'
 WHERE common_name = '드래고넷';

UPDATE marine_species SET common_name = '망둑어'
 WHERE common_name = '고비 (일반)';

UPDATE marine_species SET common_name = '옐로 망둑어'
 WHERE common_name = '옐로 고비 등 소형종';

UPDATE marine_species SET common_name = '하이핀 망둑어'
 WHERE common_name = '하이핀 클라운 고비';

UPDATE marine_species SET common_name = '왓치맨 망둑어'
 WHERE common_name = '옐로 왓치맨 고비 등 대형종';

UPDATE marine_species SET common_name = '모래 망둑어'
 WHERE common_name = '모래 체질 고비 (sand-sifting)';

UPDATE marine_species SET common_name = '놀래기'
 WHERE common_name = '래스 (일반)';

UPDATE marine_species SET common_name = '노랑놀래기'
 WHERE common_name = '옐로 래스';

UPDATE marine_species SET common_name = '버터플라이'
 WHERE common_name = '버터플라이피시 (일반)';

UPDATE marine_species SET common_name = '코퍼밴드 버터플라이'
 WHERE common_name = '코퍼밴드 · 옐로 롱노즈 버터플라이';

UPDATE marine_species SET common_name = '소형 청줄돔'
 WHERE common_name = '드워프 엔젤피시';

UPDATE marine_species SET common_name = '청줄돔'
 WHERE common_name = '엔젤피시 (일반)';

UPDATE marine_species SET common_name = '제니칸투스 청줄돔'
 WHERE common_name = 'Genicanthus 속 엔젤피시';

UPDATE marine_species SET common_name = '해마'
 WHERE common_name = '해마 · 파이프피시';

UPDATE marine_species SET common_name = '쥐치'
 WHERE common_name = '트리거피시 (일반)';

UPDATE marine_species SET common_name = '크산티크티스 쥐치'
 WHERE common_name = 'Xanthichthys 속 트리거피시';

UPDATE marine_species SET common_name = '바리'
 WHERE common_name = '그루퍼';

UPDATE marine_species SET common_name = '곰치'
 WHERE common_name = '모레이 (곰치)';

UPDATE marine_species SET common_name = '쏠배감펭'
 WHERE common_name = '라이온피시 · 스콜피온피시';

UPDATE marine_species SET common_name = '소형 복어 · 소형 거북복'
 WHERE common_name = '소형 복어 · 소형 박스피시';

UPDATE marine_species SET common_name = '대형 복어 · 대형 거북복'
 WHERE common_name = '대형 복어 · 대형 박스피시';

-- ---------------------------------------------------------------------
-- 2. 개별 종 분리 — 7건 신규
--
-- 수치는 지어내지 않는다. 원래 묶음 행의 값을 그대로 복사한다.
-- 같은 OATA 케어 그룹이라 수온 · pH · 공격성이 동일하다.
--
-- ON DUPLICATE KEY UPDATE 가 아니라 NOT EXISTS 를 쓴다.
-- 새 종 추가는 "없을 때만 넣는" 것이 맞고, 덮어쓰기는 의미가 없다.
-- ---------------------------------------------------------------------
-- 노랑꼬리자리돔 ← 탈봇자리돔 에서 분리
-- 학명은 원본 데이터에 있던 값 (분리 대상이라 여기서만 명시)
INSERT INTO marine_species
    (common_name, scientific_name, min_tank_liter,
     temp_min, temp_max, ph_min, ph_max, salinity_min, salinity_max,
     aggression, diet, reef_safe, care_level, care_note, created_at)
SELECT '노랑꼬리자리돔', 'Chrysiptera parasema', s.min_tank_liter,
       s.temp_min, s.temp_max, s.ph_min, s.ph_max, s.salinity_min, s.salinity_max,
       s.aggression, s.diet, s.reef_safe, s.care_level, s.care_note, NOW(3)
  FROM marine_species s
 WHERE s.common_name = '탈봇자리돔'
   AND NOT EXISTS (SELECT 1 FROM marine_species x
                    WHERE x.common_name = '노랑꼬리자리돔');

-- 해포리고기 ← 도미노자리돔 에서 분리
INSERT INTO marine_species
    (common_name, scientific_name, min_tank_liter,
     temp_min, temp_max, ph_min, ph_max, salinity_min, salinity_max,
     aggression, diet, reef_safe, care_level, care_note, created_at)
SELECT '해포리고기', s.scientific_name, s.min_tank_liter,
       s.temp_min, s.temp_max, s.ph_min, s.ph_max, s.salinity_min, s.salinity_max,
       s.aggression, s.diet, s.reef_safe, s.care_level, s.care_note, NOW(3)
  FROM marine_species s
 WHERE s.common_name = '도미노자리돔'
   AND NOT EXISTS (SELECT 1 FROM marine_species x
                    WHERE x.common_name = '해포리고기');

-- 도티백 ← 배슬렛 에서 분리
INSERT INTO marine_species
    (common_name, scientific_name, min_tank_liter,
     temp_min, temp_max, ph_min, ph_max, salinity_min, salinity_max,
     aggression, diet, reef_safe, care_level, care_note, created_at)
SELECT '도티백', s.scientific_name, s.min_tank_liter,
       s.temp_min, s.temp_max, s.ph_min, s.ph_max, s.salinity_min, s.salinity_max,
       s.aggression, s.diet, s.reef_safe, s.care_level, s.care_note, NOW(3)
  FROM marine_species s
 WHERE s.common_name = '배슬렛'
   AND NOT EXISTS (SELECT 1 FROM marine_species x
                    WHERE x.common_name = '도티백');

-- 로열 그라마 ← 오키드 도티백 에서 분리
INSERT INTO marine_species
    (common_name, scientific_name, min_tank_liter,
     temp_min, temp_max, ph_min, ph_max, salinity_min, salinity_max,
     aggression, diet, reef_safe, care_level, care_note, created_at)
SELECT '로열 그라마', s.scientific_name, s.min_tank_liter,
       s.temp_min, s.temp_max, s.ph_min, s.ph_max, s.salinity_min, s.salinity_max,
       s.aggression, s.diet, s.reef_safe, s.care_level, s.care_note, NOW(3)
  FROM marine_species s
 WHERE s.common_name = '오키드 도티백'
   AND NOT EXISTS (SELECT 1 FROM marine_species x
                    WHERE x.common_name = '로열 그라마');

-- 옐로롱노즈 버터플라이 ← 코퍼밴드 버터플라이 에서 분리
INSERT INTO marine_species
    (common_name, scientific_name, min_tank_liter,
     temp_min, temp_max, ph_min, ph_max, salinity_min, salinity_max,
     aggression, diet, reef_safe, care_level, care_note, created_at)
SELECT '옐로롱노즈 버터플라이', s.scientific_name, s.min_tank_liter,
       s.temp_min, s.temp_max, s.ph_min, s.ph_max, s.salinity_min, s.salinity_max,
       s.aggression, s.diet, s.reef_safe, s.care_level, s.care_note, NOW(3)
  FROM marine_species s
 WHERE s.common_name = '코퍼밴드 버터플라이'
   AND NOT EXISTS (SELECT 1 FROM marine_species x
                    WHERE x.common_name = '옐로롱노즈 버터플라이');

-- 실고기 ← 해마 에서 분리
INSERT INTO marine_species
    (common_name, scientific_name, min_tank_liter,
     temp_min, temp_max, ph_min, ph_max, salinity_min, salinity_max,
     aggression, diet, reef_safe, care_level, care_note, created_at)
SELECT '실고기', s.scientific_name, s.min_tank_liter,
       s.temp_min, s.temp_max, s.ph_min, s.ph_max, s.salinity_min, s.salinity_max,
       s.aggression, s.diet, s.reef_safe, s.care_level, s.care_note, NOW(3)
  FROM marine_species s
 WHERE s.common_name = '해마'
   AND NOT EXISTS (SELECT 1 FROM marine_species x
                    WHERE x.common_name = '실고기');

-- 쏨뱅이 ← 쏠배감펭 에서 분리
INSERT INTO marine_species
    (common_name, scientific_name, min_tank_liter,
     temp_min, temp_max, ph_min, ph_max, salinity_min, salinity_max,
     aggression, diet, reef_safe, care_level, care_note, created_at)
SELECT '쏨뱅이', s.scientific_name, s.min_tank_liter,
       s.temp_min, s.temp_max, s.ph_min, s.ph_max, s.salinity_min, s.salinity_max,
       s.aggression, s.diet, s.reef_safe, s.care_level, s.care_note, NOW(3)
  FROM marine_species s
 WHERE s.common_name = '쏠배감펭'
   AND NOT EXISTS (SELECT 1 FROM marine_species x
                    WHERE x.common_name = '쏨뱅이');

-- ---------------------------------------------------------------------
-- 3. 분리한 원본의 학명 좁히기 — 1건
--
-- 4번 "온순한 자리돔" 은 학명 칸에 두 종이 함께 들어 있었다.
--   Chrysiptera talboti, Chrysiptera parasema
-- 노랑꼬리자리돔을 별도 행으로 떼어냈으므로 탈봇 쪽은 자기 학명만 남긴다.
-- 이 단계를 빼면 두 행이 같은 학명 문자열을 공유해 종 특정이 안 된다.
-- ---------------------------------------------------------------------
UPDATE marine_species SET scientific_name = 'Chrysiptera talboti'
 WHERE common_name = '탈봇자리돔';

