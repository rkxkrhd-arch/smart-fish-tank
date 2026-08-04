package com.smartfishtank.species;

/**
 * 무척추 안전성 — {@code marine_species.invertebrate_safety} (V20260804_250).
 *
 * <p>새우·소라게·고둥 같은 클린업 크루와 같이 둘 수 있는지다.
 *
 * <p>🔴 이 값으로 <b>감점하지 않는다.</b> 어항에 무척추가 있는지 우리가 모른다 —
 * {@code tank_livestock} 은 {@code marine_species} 만 참조하고 무척추를 담지 않는다.
 * 없는 걸로 점수를 깎으면 거짓이 되므로 {@code tips} 로만 안내한다.
 */
public enum InvertebrateSafety {

    /** 잔여 먹이를 치워줘서 오히려 유익하다. 해마·실고기 2종. */
    BENEFICIAL,

    /** 특별히 위험하지 않다. 14종. */
    NEUTRAL,

    /** 종에 따라 다르다. 3종. */
    SPECIES_DEPENDENT,

    /** 무척추를 먹거나 해친다. 25종 — 가장 흔한 값이다. */
    RISK
}
