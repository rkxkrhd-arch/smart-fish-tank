package com.smartfishtank.cohabitation;

import java.util.List;

/**
 * 합사 판정 한 건과 <b>그 판정을 만든 재료</b>.
 *
 * <h2>왜 {@link CohabitationResult} 만으로는 부족한가</h2>
 *
 * {@code CohabitationResult} 는 <b>앱 화면의 계약</b>이라 화면이 그리는 것만 담는다 —
 * 후보 이름도, 어항 용량도, 지금 몇 마리를 키우는지도 없다. LLM 해설은 그것들이 있어야
 * "80L 어항에 이미 흰동가리 2마리가 있는데" 같은 문장을 쓸 수 있다.
 *
 * <p>그렇다고 {@code CohabitationResult} 에 필드를 더하면 <b>앱이 안 쓰는 값이 응답에 실린다.</b>
 * 그래서 계약은 그대로 두고, 해설에 필요한 재료를 여기 한 벌로 묶는다.
 *
 * <h2>🔴 판정을 다시 하지 않게 하려는 것이다</h2>
 *
 * 해설 쪽에서 어항을 다시 조회하면 <b>그 사이에 생물이 바뀔 수 있다.</b> 그러면 화면의
 * 배지는 "주의" 인데 해설은 다른 구성을 설명하게 된다. 같은 트랜잭션에서 한 번에 만들어
 * 함께 넘기면 그 어긋남이 생길 수 없다.
 *
 * @param quantity        사용자가 <b>추가로</b> 넣으려는 마릿수. 이미 있는 수는 {@code kept} 에 있다
 * @param tankVolumeLiter 어항 용량(L). 등록돼 있지 않으면 {@code null}
 * @param kept            지금 사육 중인 종과 마릿수. 빈 어항이면 빈 목록
 */
public record CohabitationFacts(
        CohabitationResult result,
        String candidateName,
        int quantity,
        Integer tankVolumeLiter,
        List<KeptSpecies> kept
) {

    public CohabitationFacts {
        kept = kept == null ? List.of() : List.copyOf(kept);
    }

    /** 어항에 지금 있는 종 한 줄. 같은 종이 여러 행이어도 합산해서 한 줄이다. */
    public record KeptSpecies(String commonName, int quantity) {
    }
}
