package com.smartfishtank.species;

/**
 * 입수 순서 — {@code marine_species.stocking_order} (V20260804_250).
 *
 * <p>"넣어도 되나" 와 별개로 <b>"언제 넣어야 하나"</b> 를 답한다. 영역성이 있는 종은
 * 먼저 들어가면 수조 전체를 자기 구역으로 삼아 나중에 들어온 개체를 괴롭힌다.
 *
 * <p>🔴 이 값으로 <b>감점하지 않는다.</b> 순서를 어겼는지 우리가 알 수 없고
 * (입수 이력을 기록하지 않는다), 알아도 이미 넣은 뒤라 점수를 깎아봤자 늦다.
 * {@code tips} 로만 안내한다.
 */
public enum StockingOrder {

    /** 순서 제약 없음. 37종. */
    ANY,

    /** 체형이 비슷한 개체끼리 동시에, 입식 후반부에. 블루탱 등 2종. */
    LATE_SIMULTANEOUS,

    /** 다른 종을 먼저 넣고 마지막에. 영역성 억제 목적. 5종. */
    LAST
}
