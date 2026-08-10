-- =====================================================================
-- V20260804_250 — 어종 상성 데이터 구조화 (S15P11E205-250)
--
-- 무엇을
--   V3 가 담을 컬럼이 없어 care_note 문장 안에 눌러넣은 OATA 상성 정보를
--   조회 가능한 형태로 꺼낸다. 새 정보를 만드는 것이 아니라 형태를 바꾼다.
--
--     care_note 에 문장으로 이미 있음   "합사 가능: …" 34/44 · "주의: …" 35/44
--                                      "영역성 있음" 11/44 · "[OATA:등급]" 44/44
--     care_note 에도 거의 없음         입수 순서 3/44 · 어항당 마리수 1/44
--
--   LLM 은 care_note 문장을 읽을 수 있지만 코드는 조회할 수 없다.
--   합사 판정이 태그·충돌로 분기하려면 구조화가 필요하다.
--
-- 🔴 이 마이그레이션만으로는 동작이 바뀌지 않는다
--    아직 아무 코드도 이 테이블을 읽지 않는다. 재료를 먼저 넣는 것이다.
--    판정 반영은 S15P11E205-185, 프롬프트 반영은 -240 영역이다.
--
-- 🔴 species_id 를 쓰지 않고 common_name 으로 찾는다
--    V3 의 INSERT 가 species_id 를 명시하지 않아 AUTO_INCREMENT 다.
--    같은 흰동가리가 EC2 39, 로컬 36 이다 (V20260801_1 주석).
--
-- 🔴 없는 값은 NULL 로 둔다 — 특히 territorial
--    OATA 가 territorial=true 라고 밝힌 항목만 채운다. 나머지는 "영역성이
--    없다고 확인된" 것이 아니라 "언급이 없는" 것이다. false 로 채우면 거짓이 된다.
--
-- 출처
--   OATA 케어시트. V3 · V4 · V20260803_238 과 같은 원본이다.
--   V4 대표종(흰동가리 · 블루탱)은 OATA 에 직접 대응 항목이 없어
--   소속 그룹 값을 물려받는다. V4 가 aggression·수온·pH 에 쓴 방식과 같다.
--   물려받은 사실은 care_note 에 [상속] 로 남긴다.
-- =====================================================================


-- ---------------------------------------------------------------------
-- 1. 특성 태그 — species_tag
--
-- ENUM 이 아니라 VARCHAR 인 이유: 태그는 늘어날 수 있고 MySQL ENUM 은
-- 값을 추가할 때마다 ALTER TABLE 이 필요하다.
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS species_tag (
    species_id  BIGINT      NOT NULL,
    tag         VARCHAR(30) NOT NULL,
    PRIMARY KEY (species_id, tag),
    CONSTRAINT fk_species_tag_species FOREIGN KEY (species_id)
        REFERENCES marine_species (species_id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci
  COMMENT = '어종 특성 태그 — OATA tags';


-- ---------------------------------------------------------------------
-- 2. 알려진 상성 충돌 — species_conflict
--
-- 🔴 방향 없는 쌍이다. 항상 species_a_id < species_b_id 로 저장한다
--    (LEAST/GREATEST). 그래야 (A,B) 와 (B,A) 중복을 UNIQUE 로 막는다.
--    조회하는 쪽도 두 번호를 정렬해서 찾아야 한다.
--
-- 🔴 이 표에 없다고 "안전" 이 아니다. OATA 가 명시한 7건뿐이고
--    나눈 종에 복제해 13행이 된다. 대부분의 조합은 여기 없다.
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS species_conflict (
    conflict_id   BIGINT       NOT NULL AUTO_INCREMENT,
    species_a_id  BIGINT       NOT NULL,
    species_b_id  BIGINT       NOT NULL,
    severity      ENUM('LOW','MEDIUM','HIGH') NOT NULL,
    reason        VARCHAR(255) NOT NULL,
    source        VARCHAR(40)  NOT NULL DEFAULT 'OATA',
    created_at    DATETIME(3)  NOT NULL,
    PRIMARY KEY (conflict_id),
    UNIQUE KEY uq_conflict_pair (species_a_id, species_b_id),
    KEY idx_conflict_b (species_b_id),
    CONSTRAINT fk_conflict_a FOREIGN KEY (species_a_id)
        REFERENCES marine_species (species_id),
    CONSTRAINT fk_conflict_b FOREIGN KEY (species_b_id)
        REFERENCES marine_species (species_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci
  COMMENT = '알려진 상성 충돌 — OATA knownConflicts';


-- ---------------------------------------------------------------------
-- 3. marine_species 컬럼 추가
--
-- conspecific_policy 가 ENUM 이 아닌 이유: 원본 값이 9종류이고 문구가 길다.
-- 단순화하면 정보가 사라지고, ENUM 으로 굳히면 값 추가가 번거롭다.
-- 원본 문자열을 그대로 보관한다.
-- ---------------------------------------------------------------------
ALTER TABLE marine_species
    ADD COLUMN stocking_order      ENUM('ANY','LATE_SIMULTANEOUS','LAST') NULL
        COMMENT 'OATA stockingOrder — 입수 순서',
    ADD COLUMN invertebrate_safety ENUM('BENEFICIAL','NEUTRAL','SPECIES_DEPENDENT','RISK') NULL
        COMMENT 'OATA invertebrateSafety — 무척추 안전성',
    ADD COLUMN conspecific_policy  VARCHAR(40)      NULL
        COMMENT 'OATA conspecificPolicy — 동종 합사 정책 (원본 문자열)',
    ADD COLUMN max_per_tank        TINYINT UNSIGNED NULL
        COMMENT 'OATA maxPerTank — 어항당 최대 마리 수',
    ADD COLUMN territorial         BOOLEAN          NULL
        COMMENT 'OATA territorial — true 만 채운다. NULL 은 언급 없음';


-- ---------------------------------------------------------------------
-- 4. 태그 시드 — 70행
--
-- 한 문장으로 넣는다. NOT EXISTS 라 재실행해도 중복이 생기지 않는다.
-- ---------------------------------------------------------------------
INSERT INTO species_tag (species_id, tag)
SELECT s.species_id, v.tag
  FROM marine_species s
  JOIN (
        SELECT '클라운피시' AS nm, 'TERRITORIAL' AS tag
        UNION ALL SELECT '퍼큘라클라운' AS nm, 'TERRITORIAL' AS tag
        UNION ALL SELECT '퍼큘라클라운' AS nm, 'PEACEFUL' AS tag
        UNION ALL SELECT '크로미스' AS nm, 'PEACEFUL' AS tag
        UNION ALL SELECT '탈봇자리돔' AS nm, 'PEACEFUL' AS tag
        UNION ALL SELECT '노랑꼬리자리돔' AS nm, 'PEACEFUL' AS tag
        UNION ALL SELECT '도미노자리돔' AS nm, 'BOISTEROUS' AS tag
        UNION ALL SELECT '해포리고기' AS nm, 'BOISTEROUS' AS tag
        UNION ALL SELECT '배슬렛' AS nm, 'TERRITORIAL' AS tag
        UNION ALL SELECT '배슬렛' AS nm, 'PREDATOR' AS tag
        UNION ALL SELECT '도티백' AS nm, 'TERRITORIAL' AS tag
        UNION ALL SELECT '도티백' AS nm, 'PREDATOR' AS tag
        UNION ALL SELECT '오키드 도티백' AS nm, 'TERRITORIAL' AS tag
        UNION ALL SELECT '로열 그라마' AS nm, 'TERRITORIAL' AS tag
        UNION ALL SELECT '베도라치' AS nm, 'PEACEFUL' AS tag
        UNION ALL SELECT '베도라치' AS nm, 'CORAL_NIPPER' AS tag
        UNION ALL SELECT '해조 베도라치' AS nm, 'TERRITORIAL' AS tag
        UNION ALL SELECT '해조 베도라치' AS nm, 'CORAL_NIPPER' AS tag
        UNION ALL SELECT '돛양태' AS nm, 'SHY_VULNERABLE' AS tag
        UNION ALL SELECT '돛양태' AS nm, 'FEEDING_SENSITIVE' AS tag
        UNION ALL SELECT '망둑어' AS nm, 'PEACEFUL' AS tag
        UNION ALL SELECT '옐로 망둑어' AS nm, 'SHY_VULNERABLE' AS tag
        UNION ALL SELECT '하이핀 망둑어' AS nm, 'SHY_VULNERABLE' AS tag
        UNION ALL SELECT '왓치맨 망둑어' AS nm, 'PEACEFUL' AS tag
        UNION ALL SELECT '조피시' AS nm, 'SPECIALIST_SETUP' AS tag
        UNION ALL SELECT '다트피시' AS nm, 'SHY_VULNERABLE' AS tag
        UNION ALL SELECT '다트피시' AS nm, 'FEEDING_SENSITIVE' AS tag
        UNION ALL SELECT '놀래기' AS nm, 'CORAL_NIPPER' AS tag
        UNION ALL SELECT '놀래기' AS nm, 'PREDATOR' AS tag
        UNION ALL SELECT '노랑놀래기' AS nm, 'PEACEFUL' AS tag
        UNION ALL SELECT '드래곤 래스' AS nm, 'BOISTEROUS' AS tag
        UNION ALL SELECT '드래곤 래스' AS nm, 'PREDATOR' AS tag
        UNION ALL SELECT '버터플라이' AS nm, 'CORAL_NIPPER' AS tag
        UNION ALL SELECT '버터플라이' AS nm, 'PREDATOR' AS tag
        UNION ALL SELECT '애디스 버터플라이' AS nm, 'CORAL_NIPPER' AS tag
        UNION ALL SELECT '코퍼밴드 버터플라이' AS nm, 'PEACEFUL' AS tag
        UNION ALL SELECT '코퍼밴드 버터플라이' AS nm, 'CORAL_NIPPER' AS tag
        UNION ALL SELECT '옐로롱노즈 버터플라이' AS nm, 'PEACEFUL' AS tag
        UNION ALL SELECT '옐로롱노즈 버터플라이' AS nm, 'CORAL_NIPPER' AS tag
        UNION ALL SELECT '탱 · 래빗피시' AS nm, 'BOISTEROUS' AS tag
        UNION ALL SELECT '탱 · 래빗피시' AS nm, 'TERRITORIAL' AS tag
        UNION ALL SELECT '소형 청줄돔' AS nm, 'TERRITORIAL' AS tag
        UNION ALL SELECT '소형 청줄돔' AS nm, 'CORAL_NIPPER' AS tag
        UNION ALL SELECT '청줄돔' AS nm, 'BOISTEROUS' AS tag
        UNION ALL SELECT '청줄돔' AS nm, 'TERRITORIAL' AS tag
        UNION ALL SELECT '청줄돔' AS nm, 'CORAL_NIPPER' AS tag
        UNION ALL SELECT '청줄돔' AS nm, 'PREDATOR' AS tag
        UNION ALL SELECT '제니칸투스 청줄돔' AS nm, 'PEACEFUL' AS tag
        UNION ALL SELECT '해마' AS nm, 'SHY_VULNERABLE' AS tag
        UNION ALL SELECT '해마' AS nm, 'FEEDING_SENSITIVE' AS tag
        UNION ALL SELECT '해마' AS nm, 'SPECIALIST_SETUP' AS tag
        UNION ALL SELECT '실고기' AS nm, 'SHY_VULNERABLE' AS tag
        UNION ALL SELECT '실고기' AS nm, 'FEEDING_SENSITIVE' AS tag
        UNION ALL SELECT '실고기' AS nm, 'SPECIALIST_SETUP' AS tag
        UNION ALL SELECT '쥐치' AS nm, 'PREDATOR' AS tag
        UNION ALL SELECT '쥐치' AS nm, 'BOISTEROUS' AS tag
        UNION ALL SELECT '크산티크티스 쥐치' AS nm, 'PREDATOR' AS tag
        UNION ALL SELECT '바리' AS nm, 'PREDATOR' AS tag
        UNION ALL SELECT '곰치' AS nm, 'PREDATOR' AS tag
        UNION ALL SELECT '쏠배감펭' AS nm, 'PREDATOR' AS tag
        UNION ALL SELECT '쏨뱅이' AS nm, 'PREDATOR' AS tag
        UNION ALL SELECT '소형 복어 · 소형 거북복' AS nm, 'SHY_VULNERABLE' AS tag
        UNION ALL SELECT '소형 복어 · 소형 거북복' AS nm, 'CORAL_NIPPER' AS tag
        UNION ALL SELECT '대형 복어 · 대형 거북복' AS nm, 'PREDATOR' AS tag
        UNION ALL SELECT '대형 복어 · 대형 거북복' AS nm, 'BOISTEROUS' AS tag
        UNION ALL SELECT '대형 복어 · 대형 거북복' AS nm, 'CORAL_NIPPER' AS tag
        UNION ALL SELECT '흰동가리' AS nm, 'TERRITORIAL' AS tag
        UNION ALL SELECT '흰동가리' AS nm, 'PEACEFUL' AS tag
        UNION ALL SELECT '블루탱' AS nm, 'BOISTEROUS' AS tag
        UNION ALL SELECT '블루탱' AS nm, 'TERRITORIAL' AS tag
       ) v ON v.nm = s.common_name
 WHERE NOT EXISTS (SELECT 1 FROM species_tag x
                    WHERE x.species_id = s.species_id AND x.tag = v.tag);


-- ---------------------------------------------------------------------
-- 5. 컬럼 값 시드 — 44종
--
-- 값이 없는 항목은 NULL 이다. territorial 은 true 인 것만 채운다.
-- ---------------------------------------------------------------------
UPDATE marine_species s
  JOIN (
        SELECT '클라운피시' AS nm, 'ANY' AS so, 'NEUTRAL' AS inv, 'PAIR_OK' AS cp, NULL AS mpt, TRUE AS terr
        UNION ALL SELECT '퍼큘라클라운' AS nm, 'ANY' AS so, 'NEUTRAL' AS inv, 'PAIR_OK' AS cp, NULL AS mpt, TRUE AS terr
        UNION ALL SELECT '크로미스' AS nm, 'ANY' AS so, 'NEUTRAL' AS inv, 'GROUP_OK_WITH_SQUABBLING' AS cp, NULL AS mpt, NULL AS terr
        UNION ALL SELECT '탈봇자리돔' AS nm, 'ANY' AS so, 'NEUTRAL' AS inv, NULL AS cp, NULL AS mpt, NULL AS terr
        UNION ALL SELECT '노랑꼬리자리돔' AS nm, 'ANY' AS so, 'NEUTRAL' AS inv, NULL AS cp, NULL AS mpt, NULL AS terr
        UNION ALL SELECT '도미노자리돔' AS nm, 'ANY' AS so, 'NEUTRAL' AS inv, NULL AS cp, NULL AS mpt, NULL AS terr
        UNION ALL SELECT '해포리고기' AS nm, 'ANY' AS so, 'NEUTRAL' AS inv, NULL AS cp, NULL AS mpt, NULL AS terr
        UNION ALL SELECT '배슬렛' AS nm, 'LAST' AS so, 'RISK' AS inv, 'ONE_PER_TANK' AS cp, 1 AS mpt, TRUE AS terr
        UNION ALL SELECT '도티백' AS nm, 'LAST' AS so, 'RISK' AS inv, 'ONE_PER_TANK' AS cp, 1 AS mpt, TRUE AS terr
        UNION ALL SELECT '오키드 도티백' AS nm, 'LAST' AS so, 'RISK' AS inv, 'ONE_PER_TANK' AS cp, 1 AS mpt, TRUE AS terr
        UNION ALL SELECT '로열 그라마' AS nm, 'LAST' AS so, 'RISK' AS inv, 'ONE_PER_TANK' AS cp, 1 AS mpt, TRUE AS terr
        UNION ALL SELECT '베도라치' AS nm, 'ANY' AS so, 'RISK' AS inv, 'ONE_SPECIES_PER_TANK' AS cp, 1 AS mpt, TRUE AS terr
        UNION ALL SELECT '해조 베도라치' AS nm, 'ANY' AS so, 'RISK' AS inv, 'ONE_SPECIES_PER_TANK' AS cp, 1 AS mpt, TRUE AS terr
        UNION ALL SELECT '돛양태' AS nm, 'ANY' AS so, 'NEUTRAL' AS inv, 'PAIR_OK_LARGE_TANK_ONLY' AS cp, NULL AS mpt, NULL AS terr
        UNION ALL SELECT '망둑어' AS nm, 'ANY' AS so, 'SPECIES_DEPENDENT' AS inv, NULL AS cp, NULL AS mpt, NULL AS terr
        UNION ALL SELECT '옐로 망둑어' AS nm, 'ANY' AS so, 'NEUTRAL' AS inv, NULL AS cp, NULL AS mpt, NULL AS terr
        UNION ALL SELECT '하이핀 망둑어' AS nm, 'ANY' AS so, 'NEUTRAL' AS inv, NULL AS cp, NULL AS mpt, NULL AS terr
        UNION ALL SELECT '왓치맨 망둑어' AS nm, 'ANY' AS so, 'RISK' AS inv, NULL AS cp, NULL AS mpt, NULL AS terr
        UNION ALL SELECT '모래 망둑어' AS nm, 'ANY' AS so, 'RISK' AS inv, NULL AS cp, NULL AS mpt, NULL AS terr
        UNION ALL SELECT '조피시' AS nm, 'ANY' AS so, 'RISK' AS inv, NULL AS cp, NULL AS mpt, NULL AS terr
        UNION ALL SELECT '다트피시' AS nm, 'ANY' AS so, 'NEUTRAL' AS inv, NULL AS cp, NULL AS mpt, NULL AS terr
        UNION ALL SELECT '놀래기' AS nm, 'ANY' AS so, 'RISK' AS inv, NULL AS cp, NULL AS mpt, NULL AS terr
        UNION ALL SELECT '노랑놀래기' AS nm, 'ANY' AS so, 'SPECIES_DEPENDENT' AS inv, NULL AS cp, NULL AS mpt, NULL AS terr
        UNION ALL SELECT '드래곤 래스' AS nm, 'ANY' AS so, 'RISK' AS inv, NULL AS cp, NULL AS mpt, NULL AS terr
        UNION ALL SELECT '버터플라이' AS nm, 'ANY' AS so, 'RISK' AS inv, 'MIXED_SPECIES_OK_IF_DISSIMILAR' AS cp, NULL AS mpt, NULL AS terr
        UNION ALL SELECT '애디스 버터플라이' AS nm, 'ANY' AS so, 'RISK' AS inv, 'SMALL_GROUP_OK' AS cp, NULL AS mpt, NULL AS terr
        UNION ALL SELECT '코퍼밴드 버터플라이' AS nm, 'ANY' AS so, 'RISK' AS inv, NULL AS cp, NULL AS mpt, NULL AS terr
        UNION ALL SELECT '옐로롱노즈 버터플라이' AS nm, 'ANY' AS so, 'RISK' AS inv, NULL AS cp, NULL AS mpt, NULL AS terr
        UNION ALL SELECT '탱 · 래빗피시' AS nm, 'LATE_SIMULTANEOUS' AS so, 'NEUTRAL' AS inv, 'MIXED_SPECIES_OK_IF_DISSIMILAR' AS cp, NULL AS mpt, TRUE AS terr
        UNION ALL SELECT '소형 청줄돔' AS nm, 'LAST' AS so, 'RISK' AS inv, 'ONE_PER_TANK' AS cp, 1 AS mpt, TRUE AS terr
        UNION ALL SELECT '청줄돔' AS nm, 'ANY' AS so, 'RISK' AS inv, 'PAIR_OK_SOME_SPECIES' AS cp, NULL AS mpt, TRUE AS terr
        UNION ALL SELECT '제니칸투스 청줄돔' AS nm, 'ANY' AS so, 'RISK' AS inv, 'PAIR_OK_SOME_SPECIES' AS cp, NULL AS mpt, NULL AS terr
        UNION ALL SELECT '해마' AS nm, 'ANY' AS so, 'BENEFICIAL' AS inv, NULL AS cp, NULL AS mpt, NULL AS terr
        UNION ALL SELECT '실고기' AS nm, 'ANY' AS so, 'BENEFICIAL' AS inv, NULL AS cp, NULL AS mpt, NULL AS terr
        UNION ALL SELECT '쥐치' AS nm, 'ANY' AS so, 'RISK' AS inv, 'ONE_PER_TANK' AS cp, 1 AS mpt, NULL AS terr
        UNION ALL SELECT '크산티크티스 쥐치' AS nm, 'ANY' AS so, 'SPECIES_DEPENDENT' AS inv, 'ONE_PER_TANK' AS cp, 1 AS mpt, NULL AS terr
        UNION ALL SELECT '바리' AS nm, 'ANY' AS so, 'RISK' AS inv, 'ONE_PER_TANK' AS cp, 1 AS mpt, NULL AS terr
        UNION ALL SELECT '곰치' AS nm, 'ANY' AS so, 'RISK' AS inv, 'SOME_SPECIES_OK_WITH_COVER' AS cp, NULL AS mpt, NULL AS terr
        UNION ALL SELECT '쏠배감펭' AS nm, 'ANY' AS so, 'RISK' AS inv, NULL AS cp, NULL AS mpt, NULL AS terr
        UNION ALL SELECT '쏨뱅이' AS nm, 'ANY' AS so, 'RISK' AS inv, NULL AS cp, NULL AS mpt, NULL AS terr
        UNION ALL SELECT '소형 복어 · 소형 거북복' AS nm, 'ANY' AS so, 'RISK' AS inv, NULL AS cp, NULL AS mpt, NULL AS terr
        UNION ALL SELECT '대형 복어 · 대형 거북복' AS nm, 'ANY' AS so, 'RISK' AS inv, NULL AS cp, NULL AS mpt, NULL AS terr
        UNION ALL SELECT '흰동가리' AS nm, 'ANY' AS so, 'NEUTRAL' AS inv, 'PAIR_OK' AS cp, NULL AS mpt, TRUE AS terr
        UNION ALL SELECT '블루탱' AS nm, 'LATE_SIMULTANEOUS' AS so, 'NEUTRAL' AS inv, 'MIXED_SPECIES_OK_IF_DISSIMILAR' AS cp, NULL AS mpt, TRUE AS terr
       ) v ON v.nm = s.common_name
   SET s.stocking_order      = v.so,
       s.invertebrate_safety = v.inv,
       s.conspecific_policy  = v.cp,
       s.max_per_tank        = v.mpt,
       s.territorial         = v.terr;


-- ---------------------------------------------------------------------
-- 6. 상성 충돌 시드 — OATA 7건 → 13행
--
-- 나눈 종과 상속 대표종에 복제되어 행이 늘어난다.
-- LEAST/GREATEST 로 항상 작은 번호를 A 에 넣는다.
-- ---------------------------------------------------------------------
INSERT INTO species_conflict
    (species_a_id, species_b_id, severity, reason, source, created_at)
SELECT LEAST(a.species_id, b.species_id), GREATEST(a.species_id, b.species_id),
       'HIGH', '배슬렛·도티백 시트가 소형 고비를 명시적 회피 대상으로 지정', 'OATA', NOW(3)
  FROM marine_species a, marine_species b
 WHERE a.common_name = '배슬렛' AND b.common_name = '옐로 망둑어'
   AND NOT EXISTS (SELECT 1 FROM species_conflict x
                    WHERE x.species_a_id = LEAST(a.species_id, b.species_id)
                      AND x.species_b_id = GREATEST(a.species_id, b.species_id));

INSERT INTO species_conflict
    (species_a_id, species_b_id, severity, reason, source, created_at)
SELECT LEAST(a.species_id, b.species_id), GREATEST(a.species_id, b.species_id),
       'HIGH', '배슬렛·도티백 시트가 소형 고비를 명시적 회피 대상으로 지정', 'OATA', NOW(3)
  FROM marine_species a, marine_species b
 WHERE a.common_name = '도티백' AND b.common_name = '옐로 망둑어'
   AND NOT EXISTS (SELECT 1 FROM species_conflict x
                    WHERE x.species_a_id = LEAST(a.species_id, b.species_id)
                      AND x.species_b_id = GREATEST(a.species_id, b.species_id));

INSERT INTO species_conflict
    (species_a_id, species_b_id, severity, reason, source, created_at)
SELECT LEAST(a.species_id, b.species_id), GREATEST(a.species_id, b.species_id),
       'HIGH', '배슬렛·도티백 시트가 파이프피시를 명시적 회피 대상으로 지정', 'OATA', NOW(3)
  FROM marine_species a, marine_species b
 WHERE a.common_name = '배슬렛' AND b.common_name = '해마'
   AND NOT EXISTS (SELECT 1 FROM species_conflict x
                    WHERE x.species_a_id = LEAST(a.species_id, b.species_id)
                      AND x.species_b_id = GREATEST(a.species_id, b.species_id));

INSERT INTO species_conflict
    (species_a_id, species_b_id, severity, reason, source, created_at)
SELECT LEAST(a.species_id, b.species_id), GREATEST(a.species_id, b.species_id),
       'HIGH', '배슬렛·도티백 시트가 파이프피시를 명시적 회피 대상으로 지정', 'OATA', NOW(3)
  FROM marine_species a, marine_species b
 WHERE a.common_name = '배슬렛' AND b.common_name = '실고기'
   AND NOT EXISTS (SELECT 1 FROM species_conflict x
                    WHERE x.species_a_id = LEAST(a.species_id, b.species_id)
                      AND x.species_b_id = GREATEST(a.species_id, b.species_id));

INSERT INTO species_conflict
    (species_a_id, species_b_id, severity, reason, source, created_at)
SELECT LEAST(a.species_id, b.species_id), GREATEST(a.species_id, b.species_id),
       'HIGH', '배슬렛·도티백 시트가 파이프피시를 명시적 회피 대상으로 지정', 'OATA', NOW(3)
  FROM marine_species a, marine_species b
 WHERE a.common_name = '도티백' AND b.common_name = '해마'
   AND NOT EXISTS (SELECT 1 FROM species_conflict x
                    WHERE x.species_a_id = LEAST(a.species_id, b.species_id)
                      AND x.species_b_id = GREATEST(a.species_id, b.species_id));

INSERT INTO species_conflict
    (species_a_id, species_b_id, severity, reason, source, created_at)
SELECT LEAST(a.species_id, b.species_id), GREATEST(a.species_id, b.species_id),
       'HIGH', '배슬렛·도티백 시트가 파이프피시를 명시적 회피 대상으로 지정', 'OATA', NOW(3)
  FROM marine_species a, marine_species b
 WHERE a.common_name = '도티백' AND b.common_name = '실고기'
   AND NOT EXISTS (SELECT 1 FROM species_conflict x
                    WHERE x.species_a_id = LEAST(a.species_id, b.species_id)
                      AND x.species_b_id = GREATEST(a.species_id, b.species_id));

INSERT INTO species_conflict
    (species_a_id, species_b_id, severity, reason, source, created_at)
SELECT LEAST(a.species_id, b.species_id), GREATEST(a.species_id, b.species_id),
       'HIGH', '래스가 수조 내 생먹이를 두고 드래고넷과 경쟁해 아사 위험', 'OATA', NOW(3)
  FROM marine_species a, marine_species b
 WHERE a.common_name = '돛양태' AND b.common_name = '놀래기'
   AND NOT EXISTS (SELECT 1 FROM species_conflict x
                    WHERE x.species_a_id = LEAST(a.species_id, b.species_id)
                      AND x.species_b_id = GREATEST(a.species_id, b.species_id));

INSERT INTO species_conflict
    (species_a_id, species_b_id, severity, reason, source, created_at)
SELECT LEAST(a.species_id, b.species_id), GREATEST(a.species_id, b.species_id),
       'MEDIUM', '블레니가 파이어피시 등 유사 외형 저층 어종에게 영역성을 보임', 'OATA', NOW(3)
  FROM marine_species a, marine_species b
 WHERE a.common_name = '베도라치' AND b.common_name = '다트피시'
   AND NOT EXISTS (SELECT 1 FROM species_conflict x
                    WHERE x.species_a_id = LEAST(a.species_id, b.species_id)
                      AND x.species_b_id = GREATEST(a.species_id, b.species_id));

INSERT INTO species_conflict
    (species_a_id, species_b_id, severity, reason, source, created_at)
SELECT LEAST(a.species_id, b.species_id), GREATEST(a.species_id, b.species_id),
       'MEDIUM', '블레니가 쉬림프 고비 등 유사 외형 저층 어종에게 영역성을 보임', 'OATA', NOW(3)
  FROM marine_species a, marine_species b
 WHERE a.common_name = '베도라치' AND b.common_name = '왓치맨 망둑어'
   AND NOT EXISTS (SELECT 1 FROM species_conflict x
                    WHERE x.species_a_id = LEAST(a.species_id, b.species_id)
                      AND x.species_b_id = GREATEST(a.species_id, b.species_id));

INSERT INTO species_conflict
    (species_a_id, species_b_id, severity, reason, source, created_at)
SELECT LEAST(a.species_id, b.species_id), GREATEST(a.species_id, b.species_id),
       'MEDIUM', '탱·래빗피시는 활발하여 급이 취약종의 섭식을 방해', 'OATA', NOW(3)
  FROM marine_species a, marine_species b
 WHERE a.common_name = '돛양태' AND b.common_name = '탱 · 래빗피시'
   AND NOT EXISTS (SELECT 1 FROM species_conflict x
                    WHERE x.species_a_id = LEAST(a.species_id, b.species_id)
                      AND x.species_b_id = GREATEST(a.species_id, b.species_id));

INSERT INTO species_conflict
    (species_a_id, species_b_id, severity, reason, source, created_at)
SELECT LEAST(a.species_id, b.species_id), GREATEST(a.species_id, b.species_id),
       'MEDIUM', '탱·래빗피시는 활발하여 급이 취약종의 섭식을 방해', 'OATA', NOW(3)
  FROM marine_species a, marine_species b
 WHERE a.common_name = '돛양태' AND b.common_name = '블루탱'
   AND NOT EXISTS (SELECT 1 FROM species_conflict x
                    WHERE x.species_a_id = LEAST(a.species_id, b.species_id)
                      AND x.species_b_id = GREATEST(a.species_id, b.species_id));

INSERT INTO species_conflict
    (species_a_id, species_b_id, severity, reason, source, created_at)
SELECT LEAST(a.species_id, b.species_id), GREATEST(a.species_id, b.species_id),
       'HIGH', '포식 및 위축 위험', 'OATA', NOW(3)
  FROM marine_species a, marine_species b
 WHERE a.common_name = '해마' AND b.common_name = '대형 복어 · 대형 거북복'
   AND NOT EXISTS (SELECT 1 FROM species_conflict x
                    WHERE x.species_a_id = LEAST(a.species_id, b.species_id)
                      AND x.species_b_id = GREATEST(a.species_id, b.species_id));

INSERT INTO species_conflict
    (species_a_id, species_b_id, severity, reason, source, created_at)
SELECT LEAST(a.species_id, b.species_id), GREATEST(a.species_id, b.species_id),
       'HIGH', '포식 및 위축 위험', 'OATA', NOW(3)
  FROM marine_species a, marine_species b
 WHERE a.common_name = '실고기' AND b.common_name = '대형 복어 · 대형 거북복'
   AND NOT EXISTS (SELECT 1 FROM species_conflict x
                    WHERE x.species_a_id = LEAST(a.species_id, b.species_id)
                      AND x.species_b_id = GREATEST(a.species_id, b.species_id));

-- ---------------------------------------------------------------------
-- 7. V4 대표종 상속 표시 — 2종
--
-- OATA 에 직접 대응 항목이 없어 소속 그룹 값을 물려받았다는 사실을 남긴다.
-- care_note 는 VARCHAR(500) 이고 현재 최대 236자라 여유가 있다.
-- 이미 표시가 있으면 넣지 않는다 (재실행 안전).
-- ---------------------------------------------------------------------
UPDATE marine_species
   SET care_note = CONCAT(IFNULL(care_note, ''), ' ', '[상속] 상성 데이터는 OATA 그룹 "흰동가리 · 퍼큘라흰동가리" 값을 물려받음.')
 WHERE common_name = '흰동가리'
   AND (care_note IS NULL OR care_note NOT LIKE '%[상속]%');

UPDATE marine_species
   SET care_note = CONCAT(IFNULL(care_note, ''), ' ', '[상속] 상성 데이터는 OATA 그룹 "양쥐돔 · 독가시치" 값을 물려받음.')
 WHERE common_name = '블루탱'
   AND (care_note IS NULL OR care_note NOT LIKE '%[상속]%');

