# namjun을 위한 실습 가이드 — 어종 도감 조회 API 만들기 (S15P11E205-105)

> 이 문서 하나로 **개념을 배우면서 동시에 손으로 짜서** 태스크를 끝내는 게 목표야.
> 코드를 통째로 주지 않아. 각 단계는 **뼈대(스캐폴드)** 와 `// TODO(너): ...` 빈칸으로 되어 있고,
> 그 빈칸을 네가 채우면서 배우는 구조야. 막히면 바로 아래 "확인 방법"으로 하나씩 검증하면 돼.
>
> 작업 위치(워크트리 루트):
> `/home/ssafy/orca/workspaces/S15P11E205/domain-crud-S15P11E205-104`
> 백엔드 루트: 그 안의 `backend/`

---

## 0. 시작 전 딱 3가지만

- **자바는 대소문자를 구분해.** `commonName` 과 `commonname` 은 완전히 다른 이름이야.
- **한 파일 = 한 클래스**, 파일 이름과 클래스 이름(public class)은 **똑같아야** 해. (`MarineSpecies.java` → `class MarineSpecies`)
- 이번 작업은 **읽기(조회) 전용**이야. 등록·수정·삭제(POST/PUT/DELETE)는 **안 만들어.** 데이터는 우리가 "시드(seed, 미리 심어두는 초기 데이터)"로 몇 마리 넣어두고, 그걸 조회하는 API 2개만 만든다.

---

## 1. 큰 그림 — REST API랑 CRUD가 뭔데?

### REST API
**API**(Application Programming Interface)는 "프로그램끼리 대화하는 창구"야. 우리 앱(안드로이드)이 서버한테 "어종 목록 줘"라고 요청하면 서버가 데이터를 돌려주는데, 그 창구를 **HTTP 주소 + 메서드**로 정해둔 게 **REST API**야.

- **메서드**: 요청의 "동사". 조회는 `GET`, 생성은 `POST`, 수정은 `PATCH/PUT`, 삭제는 `DELETE`. 우리는 `GET`만 쓴다.
- **경로(path)**: 요청의 "주소". 예) `GET /api/v1/species` = "어종 목록 조회".

### CRUD
데이터를 다루는 4가지 기본 동작: **C**reate(생성)·**R**ead(조회)·**U**pdate(수정)·**D**elete(삭제). 이번 태스크는 이 중 **R(조회)만** 한다.

### Spring 백엔드 5겹 — 식당으로 비유
요청 하나가 서버 안에서 이 순서로 흘러가. 각 층이 자기 일만 해:

| 층 | 하는 일 | 식당 비유 |
|---|---|---|
| **Controller** | HTTP 요청을 받고 응답을 돌려줌 | **홀 서버** — 손님 주문 받고 음식 갖다줌 |
| **DTO** | 바깥에 보여줄 데이터 모양(응답 전용 상자) | **접시** — 손님에게 낼 때 예쁘게 담는 그릇 |
| **Service** | 실제 로직/규칙 처리 (없으면 예외 등) | **주방장** — 요리하고 규칙 판단 |
| **Repository** | DB에 SQL 날려서 꺼내오기 | **창고 담당** — 재료 꺼내옴 |
| **Entity** | DB 테이블 한 줄 = 자바 객체 하나 | **재료 그 자체** — 창고 속 실제 물건 |

흐름: `요청 → Controller → Service → Repository → (DB) → Entity → DTO로 변환 → Controller가 응답`

> **왜 DTO를 따로 두냐?** Entity에는 DB 내부 사정(created_at 등)이 다 들어있어. 그걸 그대로 바깥에 노출하면 지저분하고 위험해. 그래서 "보여줄 것만 골라 담은 상자"인 DTO를 따로 만든다.

---

## 2. 이번에 만들 것

### API 2개 (읽기 전용)
| # | 메서드 | 경로 | 설명 |
|---|---|---|---|
| 42 | `GET` | `/api/v1/species` | 어종 목록. `?q=검색어` 있으면 이름으로 검색 |
| 43 | `GET` | `/api/v1/species/{speciesId}` | 어종 1마리 상세. 없으면 `SPECIES_NOT_FOUND`(404) |

- 데이터는 **시드**로 미리 심는다(3단계 ⑥).
- 이 도감은 나중에 "합사(같은 어항에 여러 종 같이 키우기) 위험도" 기능(FE-016)에서 후보종을 고를 때 쓰여. 그래서 **누구나 조회 가능한 참고용 데이터**라 로그인 없이도 볼 수 있게 열어둘 거야(5단계에서 처리).

### 다룰 테이블: `marine_species` (실제 컬럼)
`backend/src/main/resources/db/migration/V1__init.sql` 에 이미 정의돼 있어. **테이블은 이미 있으니 새로 만들지 마.** 우리는 이 컬럼에 맞춰 자바 클래스만 만든다.

| 컬럼 | DB 타입 | 자바 타입 | 뜻 |
|---|---|---|---|
| `species_id` | BIGINT (PK, 자동증가) | `Long` | 어종 고유 번호 |
| `common_name` | VARCHAR(100) NOT NULL, UNIQUE | `String` | 일반명(예: 흰동가리) |
| `scientific_name` | VARCHAR(100) | `String` | 학명 |
| `min_tank_liter` | INT | `Integer` | 최소 어항 용량(L) |
| `temp_min` / `temp_max` | DECIMAL(5,2) | `BigDecimal` | 적정 수온 범위(℃) |
| `ph_min` / `ph_max` | DECIMAL(4,2) | `BigDecimal` | 적정 pH 범위 |
| `salinity_min` / `salinity_max` | DECIMAL(5,2) | `BigDecimal` | 적정 염도 범위 |
| `aggression` | ENUM | `Aggression` | 공격성: PEACEFUL/SEMI_AGGRESSIVE/AGGRESSIVE |
| `diet` | ENUM | `Diet` | 식성: OMNIVORE/CARNIVORE/HERBIVORE |
| `reef_safe` | BOOLEAN | `Boolean` | 산호 어항에 넣어도 안전한가 |
| `care_level` | ENUM | `CareLevel` | 난이도: EASY/MEDIUM/HARD |
| `care_note` | VARCHAR(500) | `String` | 사육 메모 |
| `created_at` | DATETIME(3) NOT NULL | `LocalDateTime` | 생성 시각 |

> **DECIMAL을 왜 `BigDecimal`로?** 돈·측정값처럼 소수점 오차가 나면 안 되는 값은 `double` 대신 `BigDecimal`을 써. 자바 표준이야.

---

## 3. 단계별 실습

먼저 새 도메인 폴더를 만들자. 기존 코드는 `com.smartfishtank.common`(공통), `com.smartfishtank.global`(보안)에 있어. 우리 어종 코드는 여기에:

```
backend/src/main/java/com/smartfishtank/species/
```

이 폴더를 만들고, 아래 파일들을 하나씩 채워나가면 돼.

---

### ① Entity — `MarineSpecies.java` + enum 3개

**이게 뭐고 왜?** Entity는 "DB 테이블 한 줄 = 자바 객체 하나" 매핑이야. `@Entity`를 붙이면 JPA(자바가 DB를 자동으로 다뤄주는 기술)가 이 클래스를 `marine_species` 테이블과 연결해줘. 우리가 SQL을 직접 안 짜도 돼.

먼저 **enum 3개**부터. enum(열거형)은 "정해진 값만 골라 쓰는 타입"이야. 각각 별도 파일로 만들어(예: `Aggression.java`):

```java
// backend/src/main/java/com/smartfishtank/species/Aggression.java
package com.smartfishtank.species;

public enum Aggression {
    // TODO(너): V1__init.sql의 aggression ENUM 값 3개를 그대로 나열 (PEACEFUL, SEMI_AGGRESSIVE, AGGRESSIVE)
}
```
같은 방식으로 `Diet.java`(OMNIVORE/CARNIVORE/HERBIVORE), `CareLevel.java`(EASY/MEDIUM/HARD)도 만들어.

> ⚠️ enum 값 철자는 SQL과 **한 글자도 다르면 안 돼.** DB의 ENUM 문자열과 자바 enum 이름이 정확히 같아야 매핑돼.

이제 Entity 본체:

```java
// backend/src/main/java/com/smartfishtank/species/MarineSpecies.java
package com.smartfishtank.species;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity                       // 이 클래스는 DB 테이블과 매핑된다
@Table(name = "marine_species")   // 매핑할 테이블 이름
@Getter                       // Lombok: 모든 필드 getter 자동 생성
@NoArgsConstructor            // JPA는 기본 생성자가 필요함
public class MarineSpecies {

    @Id                                              // 이 필드가 기본키(PK)
    @GeneratedValue(strategy = GenerationType.IDENTITY)  // AUTO_INCREMENT 위임
    private Long speciesId;

    private String commonName;      // JPA가 camelCase→snake_case로 자동 변환 (commonName↔common_name)

    // TODO(너): scientificName, minTankLiter 필드 선언 (타입은 2장 표 참고)

    // TODO(너): temp_min/max, ph_min/max, salinity_min/max 6개를 BigDecimal로 선언

    @Enumerated(EnumType.STRING)    // enum을 숫자(0,1) 말고 문자열로 저장/조회
    private Aggression aggression;

    // TODO(너): diet(@Enumerated 붙여서), reefSafe(Boolean), careLevel(@Enumerated), careNote(String) 선언

    private LocalDateTime createdAt;
}
```

> **`@Enumerated(EnumType.STRING)`를 왜 꼭?** 안 붙이면 JPA가 enum을 0,1,2 숫자로 저장하려 해. 우리 DB는 `'PEACEFUL'` 같은 문자열 ENUM이라 반드시 `STRING`이어야 맞아.
>
> **왜 필드 이름은 camelCase인데 컬럼은 snake_case인데 되지?** Spring Boot 기본 설정이 `commonName` ↔ `common_name` 을 자동 변환해줘. 그래서 `@Column`을 안 써도 대부분 맞아떨어져.

**확인 방법:** 이 단계만으로는 실행 안 해. 대신 4단계에서 `./gradlew bootRun` 했을 때 앱이 뜨면 성공(ddl-auto=validate라 필드가 테이블과 안 맞으면 부팅이 실패해서 바로 알 수 있어).

---

### ② Repository — `MarineSpeciesRepository.java`

**이게 뭐고 왜?** Repository는 DB에서 데이터를 꺼내오는 "창고 담당". `JpaRepository`를 상속(extends)만 하면 `findAll()`, `findById()` 같은 기본 조회 메서드를 **공짜로** 얻어. 검색은 메서드 이름만 규칙에 맞게 지으면 JPA가 SQL을 자동 생성해줘(이걸 "쿼리 메서드"라고 해).

```java
// backend/src/main/java/com/smartfishtank/species/MarineSpeciesRepository.java
package com.smartfishtank.species;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface MarineSpeciesRepository
        extends JpaRepository<MarineSpecies, Long> {   // <엔티티, PK타입>

    // 목록 전체는 findAll() 이 이미 제공됨 → 따로 안 만들어도 됨

    // 이름으로 검색: 대소문자 무시 + 부분일치.
    // TODO(너): 아래 메서드 이름을 완성해라. common_name에 keyword가 포함된 것을 찾는다.
    //   힌트 규칙:  findBy + 필드명 + Containing + IgnoreCase
    //   예)  List<MarineSpecies> findByCommonName_____________(String keyword);
    List<MarineSpecies> /* TODO(너): 메서드 시그니처 완성 */ ;
}
```

> **쿼리 메서드 규칙 한 줄:** `findByCommonNameContainingIgnoreCase("니모")` → `WHERE LOWER(common_name) LIKE LOWER('%니모%')` 로 번역돼. `Containing`=부분일치, `IgnoreCase`=대소문자 무시.

**확인 방법:** 4단계 실행 후 검색이 되는지로 확인. 지금은 컴파일만 통과하면 됨.

---

### ③ DTO — `SpeciesResponse.java` (record)

**이게 뭐고 왜?** 앞서 말한 "접시". 바깥(앱)에 내보낼 필드만 담는 응답 전용 상자야. **record**는 자바에서 "값만 담는 불변 상자"를 짧게 만드는 문법이야(getter·생성자 자동).

```java
// backend/src/main/java/com/smartfishtank/species/SpeciesResponse.java
package com.smartfishtank.species;

import java.math.BigDecimal;

public record SpeciesResponse(
        Long speciesId,
        String commonName,
        String scientificName,
        Integer minTankLiter,
        BigDecimal tempMin,
        BigDecimal tempMax,
        // TODO(너): phMin, phMax, salinityMin, salinityMax 선언
        Aggression aggression,
        Diet diet,
        Boolean reefSafe,
        CareLevel careLevel,
        String careNote
) {
    // Entity → DTO 변환 도우미. Service가 이걸 호출해서 접시에 담는다.
    public static SpeciesResponse from(MarineSpecies s) {
        return new SpeciesResponse(
                s.getSpeciesId(),
                s.getCommonName(),
                // TODO(너): s.getXxx() 들을 위 필드 순서 그대로 나열해서 채워라
                //           (createdAt은 응답에 안 넣으니 빼기)
        );
    }
}
```

> **`from`을 왜 만들까?** "Entity를 DTO로 바꾸는 방법"을 한 곳에 모아두면, Service 코드가 깔끔해지고 재사용돼. `SpeciesResponse.from(entity)` 한 줄이면 변환 끝.

**확인 방법:** 컴파일 통과 + 4단계에서 응답 JSON 필드가 이 순서로 나오면 성공.

---

### ④ Service — `SpeciesService.java` (+ 에러코드 추가)

**이게 뭐고 왜?** "주방장". 목록/검색/상세 로직을 여기서 처리하고, 상세 조회 시 어종이 없으면 `SPECIES_NOT_FOUND` 예외를 던진다.

**먼저 에러코드부터 추가하자.** 지금 `ErrorCode`에는 공통 코드(C001 등)만 있어. 도감용 코드를 규칙(접두어+3자리)대로 하나 추가해:

`backend/src/main/java/com/smartfishtank/common/exception/ErrorCode.java` 를 열어서, 공통 코드들 아래에 한 줄 추가:

```java
    // 어종 (S###)
    // TODO(너): 아래 형식으로 SPECIES_NOT_FOUND 를 추가해라. HTTP는 404(NOT_FOUND), 코드는 "S001".
    //   SPECIES_NOT_FOUND(HttpStatus.NOT_FOUND, "S001", "어종을 찾을 수 없습니다."),
```
> ⚠️ enum은 항목을 **쉼표로 잇고 마지막만 세미콜론**이야. 추가한 항목 뒤가 마지막이 아니면 `,`, 마지막이면 `;` 인지 확인해.

이제 Service:

```java
// backend/src/main/java/com/smartfishtank/species/SpeciesService.java
package com.smartfishtank.species;

import com.smartfishtank.common.exception.BusinessException;
import com.smartfishtank.common.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;

@Service                                  // 이 클래스는 Service 층 빈(bean)
@RequiredArgsConstructor                  // final 필드를 받는 생성자 자동 생성(=의존성 주입)
@Transactional(readOnly = true)           // 읽기 전용 트랜잭션
public class SpeciesService {

    private final MarineSpeciesRepository repository;   // 위 생성자로 자동 주입됨

    /** 목록 + 검색: q가 비어있으면 전체, 있으면 이름 검색 */
    public List<SpeciesResponse> getSpecies(String q) {
        List<MarineSpecies> found;
        if (q == null || q.isBlank()) {
            // TODO(너): repository로 전체 목록을 가져와 found에 넣기 (힌트: findAll())
        } else {
            // TODO(너): ②에서 만든 검색 메서드로 q에 해당하는 목록을 found에 넣기
        }
        // TODO(너): found의 각 MarineSpecies를 SpeciesResponse.from(...)으로 변환해 List로 반환
        //   힌트: found.stream().map(SpeciesResponse::from).toList();
        return /* TODO(너) */ ;
    }

    /** 상세: 없으면 SPECIES_NOT_FOUND */
    public SpeciesResponse getSpeciesDetail(Long speciesId) {
        MarineSpecies entity = repository.findById(speciesId)
                // TODO(너): 값이 없을 때 BusinessException을 던져라.
                //   힌트: .orElseThrow(() -> new BusinessException(ErrorCode.SPECIES_NOT_FOUND));
                ;
        // TODO(너): entity를 SpeciesResponse로 변환해서 반환
        return /* TODO(너) */ ;
    }
}
```

> **`findById`가 왜 바로 객체를 안 주고 `Optional`을 줄까?** 자바는 "없을 수도 있는 값"을 `Optional`이라는 상자로 감싸서 줘. `.orElseThrow(...)`는 "상자가 비었으면 이 예외를 던져라"는 뜻이야. 우리가 던진 `BusinessException`은 이미 있는 `GlobalExceptionHandler`가 자동으로 404 JSON으로 바꿔줘 — 우리가 응답을 직접 안 만들어도 돼.

**확인 방법:** 4단계에서 없는 id(예: `/species/99999`)를 조회했을 때 `success:false`, `code:"S001"` 이 나오면 성공.

---

### ⑤ Controller — `SpeciesController.java` (+ 보안 경로 열기)

**이게 뭐고 왜?** "홀 서버". HTTP 요청을 받아 Service를 호출하고, 결과를 공통 응답봉투 `ApiResponse`에 담아 돌려줘.

우리 프로젝트의 응답봉투(`common/response/ApiResponse.java`)는 이렇게 생겼어:
- 성공: `ApiResponse.ok(data)` → `{ "success": true, "data": ..., "error": null }`
- 실패는 Service가 예외를 던지면 핸들러가 알아서 `{ "success": false, ... }`로 만들어줌.

```java
// backend/src/main/java/com/smartfishtank/species/SpeciesController.java
package com.smartfishtank.species;

import com.smartfishtank.common.response.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController                          // 이 클래스는 REST 컨트롤러
@RequestMapping("/api/v1/species")       // 이 클래스의 공통 앞부분 경로
@RequiredArgsConstructor
public class SpeciesController {

    private final SpeciesService service;

    /** GET /api/v1/species?q=... */
    @GetMapping
    public ApiResponse<List<SpeciesResponse>> list(
            @RequestParam(required = false) String q) {   // ?q= 는 없어도 됨
        // TODO(너): service.getSpecies(q) 결과를 ApiResponse.ok(...)로 감싸서 반환
        return /* TODO(너) */ ;
    }

    /** GET /api/v1/species/{speciesId} */
    @GetMapping("/{speciesId}")
    public ApiResponse<SpeciesResponse> detail(
            @PathVariable Long speciesId) {     // 경로의 {speciesId}를 받음
        // TODO(너): service.getSpeciesDetail(speciesId) 결과를 ApiResponse.ok(...)로 감싸서 반환
        return /* TODO(너) */ ;
    }
}
```

> **`@RequestParam` vs `@PathVariable`?** `?q=니모`처럼 `?` 뒤에 붙는 건 `@RequestParam`. `/species/3`처럼 경로 자체에 박힌 값은 `@PathVariable`.

**⚠️ 꼭 해야 하는 보안 설정 한 가지.**
우리 프로젝트는 기본적으로 **모든 요청에 로그인(JWT 토큰)을 요구**해(`SecurityConfig`의 `anyRequest().authenticated()`). 그런데 로그인 기능(-58)은 아직 안 만들어졌고, 도감은 참고용 공개 데이터라 로그인 없이 열어줄 거야. 안 열면 조회할 때 **401 Unauthorized**가 떠서 테스트를 못 해.

`backend/src/main/java/com/smartfishtank/common/config/SecurityConfig.java` 의 `PUBLIC_PATHS` 배열에 species 경로를 추가해:

```java
    private static final String[] PUBLIC_PATHS = {
            "/api/v1/auth/**",
            // TODO(너): 아래 두 줄을 추가해라 (목록/상세 모두 열기)
            //   "/api/v1/species",
            //   "/api/v1/species/**",
            "/swagger-ui.html",
            ... (나머지는 그대로)
    };
```

**확인 방법:** 4단계 참고. 401이 뜨면 이 설정을 빠뜨린 거야.

---

### ⑥ 시드 데이터 — `SpeciesSeeder.java` (CommandLineRunner)

**이게 뭐고 왜?** 조회할 데이터가 DB에 있어야 테스트가 되지. "시드"는 앱이 켜질 때 초기 데이터를 심어두는 걸 말해.

**방법 선택 (비전공자 기준):**
- **CommandLineRunner (추천 ✅)** — 앱 부팅 직후 자바 코드로 "비어있으면 심기"를 실행. 우리가 만든 Repository를 그대로 쓰고, application.yml을 건드릴 필요가 없어(그 파일은 인프라팀 소유라 수정 금지). 여러 번 켜도 중복 안 생기게 만들기 쉬움.
- **data.sql** — 순수 SQL로 심는 방식. 간단해 보이지만, 우리는 Flyway를 쓰고 있어서 `application.yml`에 별도 설정을 추가해야 동작해. 그 파일은 수정 금지라 이번엔 부적합.

→ **CommandLineRunner로 간다.**

```java
// backend/src/main/java/com/smartfishtank/species/SpeciesSeeder.java
package com.smartfishtank.species;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

@Component                        // 스프링이 부팅 때 자동 실행할 컴포넌트
@RequiredArgsConstructor
public class SpeciesSeeder implements CommandLineRunner {

    private final MarineSpeciesRepository repository;

    @Override
    public void run(String... args) {
        // 이미 데이터가 있으면 다시 안 심는다(중복 방지)
        if (repository.count() > 0) {
            return;
        }
        // TODO(너): MarineSpecies 인스턴스를 2~3마리 만들어 repository.save(...) 로 저장해라.
        //   문제: MarineSpecies에 아직 "값을 넣는 방법"이 없다!
        //   → 아래 안내대로 Entity에 생성용 정적 메서드나 빌더를 먼저 추가하고 쓰면 된다.
    }
}
```

**값을 어떻게 넣지?** 지금 `MarineSpecies`에는 `@NoArgsConstructor`(빈 생성자)만 있고 setter가 없어(Entity에 setter 남발은 안 좋은 습관이라 일부러 뺐어). 그래서 **생성용 정적 팩토리 메서드**를 Entity에 하나 추가하자. `MarineSpecies.java` 안에 넣어:

```java
    // MarineSpecies.java 안에 추가 — 시드/생성용
    public static MarineSpecies of(String commonName, String scientificName,
                                   Integer minTankLiter,
                                   Aggression aggression, Diet diet,
                                   Boolean reefSafe, CareLevel careLevel,
                                   String careNote) {
        MarineSpecies s = new MarineSpecies();
        s.commonName = commonName;
        s.scientificName = scientificName;
        s.minTankLiter = minTankLiter;
        s.aggression = aggression;
        s.diet = diet;
        s.reefSafe = reefSafe;
        s.careLevel = careLevel;
        s.careNote = careNote;
        s.createdAt = java.time.LocalDateTime.now();   // created_at은 NOT NULL이라 꼭 채운다
        // TODO(너): 수온/pH/염도 범위(6개 BigDecimal)도 파라미터로 받아 채우고 싶으면 확장해봐 (선택)
        return s;
    }
```

이제 Seeder의 TODO를 이렇게 채워(예시 데이터 — 값은 자유롭게):

```java
        // 예시 (이런 식으로 2~3마리)
        repository.save(MarineSpecies.of(
                "흰동가리", "Amphiprion ocellaris", 40,
                Aggression.PEACEFUL, Diet.OMNIVORE, true, CareLevel.EASY,
                "입문자용. 말미잘과 공생."));
        // TODO(너): 블루탱(PARACANTHURUS), 파랑쥐돔 등 1~2마리 더 save() 해라
```

> `created_at`이 `NOT NULL`인 걸 놓치면 저장할 때 DB 에러가 나. 팩토리에서 꼭 `now()`로 채웠는지 확인해.

**확인 방법:** 앱을 켜고 `GET /api/v1/species` 했을 때 심은 마리 수만큼 나오면 성공. 앱을 다시 켜도 개수가 안 늘어나야(중복 방지 잘 됨) 정상.

---

## 4. 로컬 실행 · 확인

### (1) 인프라(DB, 캐시) 먼저 띄우기
워크트리 **루트**(backend의 상위)에서:
```bash
cd /home/ssafy/orca/workspaces/S15P11E205/domain-crud-S15P11E205-104
docker compose up -d mysql redis
```
`-d`는 백그라운드 실행. `docker compose ps` 로 `sft-mysql`, `sft-redis`가 `healthy`인지 확인해.

> `.env`가 없다고 하면 `.env.example`을 복사해서 `.env`로 만들고(값 채우기), 다시 실행. DB 접속 기본값은 localhost:3306 / smartfishtank.

### (2) 백엔드 실행
```bash
cd backend
./gradlew bootRun
```
- 부팅 로그에 `Started SmartFishTankApplication` 이 뜨면 성공.
- 만약 **필드 이름/타입이 테이블과 안 맞으면**(ddl-auto=validate) 여기서 부팅이 실패해. 로그의 `Schema-validation` 메시지를 읽으면 어느 컬럼이 안 맞는지 알려줘.

### (3) 호출해보기
서버는 `localhost:8080` 이야(로컬 기준).

**curl로:**
```bash
curl "http://localhost:8080/api/v1/species"
curl "http://localhost:8080/api/v1/species?q=흰동"
curl "http://localhost:8080/api/v1/species/1"
curl "http://localhost:8080/api/v1/species/99999"   # SPECIES_NOT_FOUND 확인
```

**Swagger UI로(브라우저, 더 편함):**
`http://localhost:8080/swagger-ui.html` 접속 → "v1" 그룹에 `species` 항목 2개가 보이면 성공. `Try it out` 버튼으로 바로 호출 가능.

**기대 응답(성공):**
```json
{ "success": true,
  "data": [ { "speciesId": 1, "commonName": "흰동가리", "aggression": "PEACEFUL", ... } ],
  "error": null }
```
**기대 응답(없는 id):**
```json
{ "success": false, "data": null,
  "error": { "code": "S001", "message": "어종을 찾을 수 없습니다." } }
```

---

## 5. 자주 나는 실수 (막히면 여기부터 봐)

- **401 Unauthorized**: 5단계의 `PUBLIC_PATHS`에 species 경로 추가를 빠뜨림. → 가장 흔함.
- **대소문자**: `commonName`을 `commonname`/`CommonName`으로 썼다. 자바는 다 다른 이름으로 취급해.
- **import 누락**: `Cannot find symbol` 에러 대부분이 이것. 클래스 이름 위에 빨간 줄이 뜨면 import를 안 한 거야. IDE의 자동 import(보통 `Alt+Enter`)를 써.
- **`@Annotation` 빠짐**: `@Entity` 없으면 테이블 매핑 안 됨, `@Service`/`@RestController`/`@Component` 없으면 스프링이 그 클래스를 아예 모름(주입 실패 → `NoSuchBeanDefinition`).
- **`@Enumerated(EnumType.STRING)` 안 붙임**: enum이 숫자로 저장돼 조회가 깨지거나 validate 실패.
- **enum 세미콜론/쉼표**: `ErrorCode`에 항목 추가할 때 마지막 항목만 `;`, 나머지는 `,`.
- **created_at NULL**: 시드 저장 시 `createdAt`을 안 채우면 DB가 NOT NULL 위반으로 거부.

**컴파일 에러 메시지 읽는 법:**
```
MarineSpecies.java:23: error: cannot find symbol
        private Aggresion aggression;    // 오타!
                ^
  symbol:   class Aggresion
```
→ `파일명:줄번호: error: 무슨 에러` 순서야. **줄 번호**로 바로 가서, `symbol:` 이 못 찾겠다는 이름을 확인해(여기선 `Aggression` 오타). 에러는 위에서부터 하나씩 고쳐 — 앞 에러 하나가 아래 에러 여러 개를 만들기도 해.

---

## 6. 다음 예고 — S15P11E205-106 (사육 생물 full CRUD)

이번엔 조회(R)만 했지만, 다음 태스크는 `tank_livestock`(어항에 실제로 넣은 생물) 테이블로 **full CRUD**를 만든다. 즉 `POST /tanks/{tankId}/livestock`(등록), `PATCH .../{id}`(수정: 마릿수·별명 변경), `DELETE .../{id}`(삭제)가 추가돼. 이번에 안 배운 것들을 그때 배워: 요청 본문을 받는 `@RequestBody`, 입력값 검증(`@Valid`, `@NotNull`), 수정용 DTO, 그리고 "내 어항인지" 확인하는 소유권 체크(`TANK_FORBIDDEN`). 이번 5겹 구조가 그대로 재사용되니, 여기서 흐름(Controller→Service→Repository→Entity↔DTO)을 확실히 손에 익혀두면 다음은 훨씬 수월할 거야. 화이팅!