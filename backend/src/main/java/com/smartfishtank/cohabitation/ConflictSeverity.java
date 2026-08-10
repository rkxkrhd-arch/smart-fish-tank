package com.smartfishtank.cohabitation;

/**
 * 상성 충돌 심각도 — {@code species_conflict.severity} (V20260804_250).
 *
 * <p>OATA 가 명시한 충돌에만 붙는다. 현재 데이터는 HIGH 9쌍 · MEDIUM 4쌍이고
 * LOW 는 아직 없다 — 나중에 다른 출처가 들어올 자리로 남겨뒀다.
 */
public enum ConflictSeverity {

    /** 참고 수준. 현재 데이터에 없다. */
    LOW,

    /** 주의. 영역성·섭식 방해 등. */
    MEDIUM,

    /** 포식·아사 위험. 합사하면 죽을 수 있다. */
    HIGH
}
