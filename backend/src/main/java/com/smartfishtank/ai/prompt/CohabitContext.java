package com.smartfishtank.ai.prompt;

import com.smartfishtank.alert.domain.Stage;
import com.smartfishtank.cohabitation.CohabitationFacts;
import com.smartfishtank.cohabitation.CohabitationResult;

import java.util.ArrayList;
import java.util.List;

/**
 * 합사 해설 지시문의 재료. <b>DB 도 스프링도 모른다.</b>
 *
 * <h2>🔴 어종의 원본 속성을 담지 않는다</h2>
 *
 * {@code aggression}·{@code tags}·{@code minTankLiter} 같은 원자료를 넣고 싶어지지만
 * <b>일부러 뺐다.</b> 그것들은 이미 {@link CohabitationResult#pairwise} 의 {@code reason} 과
 * {@code tips} 에 <b>규칙이 해석한 형태</b>로 들어 있다.
 *
 * <p>원자료를 함께 주면 모델이 <b>자기 나름대로 다시 판단한다.</b> 그러면 배지는 "위험"
 * 인데 해설은 "온순한 종이라 무난합니다" 가 나오는데, 둘 다 그럴듯해서 어느 쪽이 틀렸는지
 * 화면만 봐서는 알 수 없다. {@code GraphPromptBuilder} 가 "알림이 없으면 원인을 아예 묻지
 * 않는다" 로 막은 것과 같은 함정이다 — <b>근거로 쓸 것만 주고, 그 밖은 주지 않는다.</b>
 *
 * <h2>후보는 언제나 한 종이다</h2>
 *
 * 사용자가 여러 종을 고를 수 있지만 판정도 해설도 종마다 따로 만든다. 그래서 이 record 에
 * "다른 후보" 자리가 없다. 후보끼리의 궁합은 <b>규칙이 판정하지 않는 것</b>이라,
 * 재료에 넣으면 모델이 근거 없이 답하게 된다.
 *
 * @param stageLabel 한글 등급("정상"·"주의"·"위험"). 모델에게 영문 enum 을 보내지 않는다 —
 *                   {@code GraphPromptBuilder.intervalLabel} 과 같은 판단이다
 * @param score      0~100. <b>높을수록 좋다</b>. 지시문이 그 방향을 명시한다
 */
public record CohabitContext(
        String candidateName,
        int quantity,
        Integer tankVolumeLiter,
        List<KeptNote> kept,
        String stageLabel,
        int score,
        String verdict,
        List<PairNote> pairwise,
        List<String> tips
) {

    public CohabitContext {
        kept = kept == null ? List.of() : List.copyOf(kept);
        pairwise = pairwise == null ? List.of() : List.copyOf(pairwise);
        tips = tips == null ? List.of() : List.copyOf(tips);
    }

    /** 지금 어항에 있는 종 한 줄. */
    public record KeptNote(String commonName, int quantity) {
    }

    /** 기존 종 하나와의 1:1 판정. {@code reason} 은 규칙이 만든 완성된 문장이다. */
    public record PairNote(String targetName, String stageLabel, String reason) {
    }

    /**
     * 판정 결과 한 벌을 그대로 옮긴다. <b>여기서 값을 다시 계산하지 않는다</b> —
     * 계산이 두 곳에 생기면 화면과 해설이 다른 점수를 말하게 된다.
     */
    public static CohabitContext from(CohabitationFacts facts) {
        CohabitationResult result = facts.result();

        List<KeptNote> kept = new ArrayList<>(facts.kept().size());
        for (CohabitationFacts.KeptSpecies species : facts.kept()) {
            kept.add(new KeptNote(species.commonName(), species.quantity()));
        }

        List<PairNote> pairwise = new ArrayList<>(result.pairwise().size());
        for (CohabitationResult.PairwiseCompat pair : result.pairwise()) {
            pairwise.add(new PairNote(pair.targetName(), korean(pair.stage()), pair.reason()));
        }

        return new CohabitContext(
                facts.candidateName(), facts.quantity(), facts.tankVolumeLiter(), kept,
                korean(result.stage()), result.score(), result.summary(), pairwise, result.tips());
    }

    /**
     * 등급의 한글 이름.
     *
     * <p>{@code WARNING}("경고")은 암모니아 4단계 때문에 존재하고 합사에서는 나오지 않지만,
     * {@code switch} 가 전체 값을 덮어야 컴파일된다 — 나중에 값이 늘어도 여기서 빠뜨려
     * 터지지 않게 한다({@code CohabitationJudge.summarize} 와 같은 처리).
     */
    private static String korean(Stage stage) {
        return switch (stage) {
            case NORMAL -> "정상";
            case CAUTION -> "주의";
            case WARNING -> "경고";
            case DANGER -> "위험";
        };
    }
}
