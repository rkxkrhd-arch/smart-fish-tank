package com.smartfishtank.species;

/**
 * 어종 특성 태그 — {@code species_tag.tag} (V20260804_250).
 *
 * <h2>왜 aggression 3단계로는 부족한가</h2>
 *
 * {@link Aggression} 은 "얼마나 공격적인가" 한 축만 본다. 그런데 합사가 깨지는 원인은
 * 여러 갈래다 — 잡아먹히거나, 먹이를 못 먹거나, 영역을 빼앗기거나, 산호가 상한다.
 * 태그는 그 원인을 갈라준다.
 *
 * <pre>
 * 흰동가리   PEACEFUL 인데 TERRITORIAL 이다   → 온순하지만 자기 구역은 지킨다
 * 돛양태     LOW 인데 SHY_VULNERABLE 다       → 안 싸우지만 밀려서 굶는다
 * </pre>
 *
 * 둘 다 공격성만 보면 "온순 + 온순 = 안전" 이 되지만, 실제로 OATA 는 흰동가리가
 * 소심한 종을 피해야 한다고 적어놨다.
 *
 * <h2>🔴 값을 늘릴 때</h2>
 *
 * DB 는 {@code VARCHAR(30)} 이라 스키마 변경 없이 새 태그가 들어올 수 있다.
 * 여기 없는 문자열이 오면 {@code @Enumerated(STRING)} 이 매핑에서 터진다.
 * 태그를 추가하는 마이그레이션을 쓸 때 이 enum 도 같이 늘려야 한다.
 */
public enum SpeciesTag {

    /** 입에 들어가는 것을 잡아먹는다. 11종. */
    PREDATOR,

    /** 산호나 조개를 쪼을 수 있다. reef 어항에서 문제가 된다. 11종. */
    CORAL_NIPPER,

    /** 온순하다. 다만 TERRITORIAL 과 함께 붙는 경우가 있다(흰동가리). 12종. */
    PEACEFUL,

    /** 자기 구역을 지킨다. 나중에 들어온 개체를 괴롭힌다. 12종. */
    TERRITORIAL,

    /** 활발하고 시끄럽다. 차분한 종의 섭식을 방해한다. 8종. */
    BOISTEROUS,

    /** 소심해서 위축된다. 활발한 종과 두면 숨어서 안 나온다. 7종. */
    SHY_VULNERABLE,

    /** 급이에 민감하다. 먹이 경쟁에서 밀리면 아사한다. 4종. */
    FEEDING_SENSITIVE,

    /** 전용 수조 구성이 필요하다. 일반 커뮤니티 수조에 부적합. 3종. */
    SPECIALIST_SETUP
}
