package com.smartfishtank.ai.prompt;

import com.smartfishtank.ai.prompt.CohabitContext.KeptNote;
import com.smartfishtank.ai.prompt.CohabitContext.PairNote;
import org.springframework.stereotype.Component;

/**
 * {@link CohabitContext} → 합사 해설용 지시문. <b>순수 함수다.</b>
 *
 * <h2>🔴 모델은 판정하지 않는다. 이미 내려진 판정을 설명한다</h2>
 *
 * 이것이 이 지시문의 전부다. 등급과 점수는 {@code CohabitationJudge} 가 소유하고
 * <b>화면의 배지가 그 값을 그린다.</b> 모델이 자기 판단으로 "괜찮습니다" 라고 쓰면
 * 배지는 빨간데 문장은 안심시키는 화면이 되고, 사용자는 문장을 믿는다.
 *
 * <p>그래서 규칙이 만든 것을 <b>전부</b> 입력에 넣는다 — 등급·점수·요약·1:1 이유·참고사항.
 * 반대로 어종의 원본 속성({@code aggression}·태그)은 <b>넣지 않는다.</b> 이유는
 * {@link CohabitContext} javadoc 에 있다: 원자료를 주면 모델이 다시 판단한다.
 *
 * <h2>다른 후보를 언급하지 못하게 한다</h2>
 *
 * 사용자는 한 번에 여러 종을 고르지만 판정도 해설도 <b>종마다 따로</b> 만든다.
 * 지시문에 명시적으로 못을 박는 이유는, 입력에 없어도 모델이 "함께 고르신 다른 어종과도"
 * 같은 문장을 만들어내기 때문이다. 후보끼리의 궁합은 <b>우리가 판정하지 않는 것</b>이라
 * 그 문장은 근거가 아예 없다.
 *
 * <h2>🔴 문자열 조립 주의 — 텍스트 블록은 줄 끝 공백을 지운다</h2>
 *
 * {@code """ ... AND """ + X} 가 {@code "ANDNOT"} 이 되어 500 이 난 전례가 있다
 * ({@code -244} 핫픽스 {@code !69}). {@link GraphPromptBuilder} 와 같이 <b>텍스트 블록을
 * 이어 붙이지 않고</b> 줄 단위로 완결된 조각만 {@code append} 한다.
 */
@Component
public class CohabitPromptBuilder {

    /**
     * 지시문 버전. {@link GraphPromptBuilder#VERSION}·{@link ReportPromptBuilder#VERSION} 과
     * 같은 목적이다 — 나중에 "왜 이 해설만 이상한가" 를 볼 때 모델이 바뀐 것인지
     * 우리 지시문이 바뀐 것인지 구분할 단서다.
     */
    public static final String VERSION = "cohabit-p1";

    private static final String UNKNOWN = "확인 안 됨";

    /**
     * 절이 있든 없든 같은 부분.
     *
     * <p>🔴 <b>1번 항목이 특정 절을 가리키지 않는다.</b> 처음에는 "[판정 근거] 에 적힌 것을
     * 근거로" 라고 썼는데, 빈 어항이면 그 절 자체가 만들어지지 않아 <b>없는 절을 가리키는
     * 지시문</b>이 나갔다. 모델은 그럴 때 근거를 지어내거나 "근거가 제시되지 않았습니다"
     * 같은 문장을 화면에 내보낸다. 그래서 언제나 존재하는 {@code [판정]} 을 가리킨다.
     */
    private static final String INSTRUCTION_HEAD = """
            너는 해수 어항을 돌보는 사람을 돕는 도우미다.
            아래 [판정] 은 이 어항에 어떤 어종을 넣어도 되는지 규칙으로 이미 판정한 결과다.
            너는 이 판정을 사용자가 이해할 수 있게 풀어 설명한다.
            JSON 객체 하나만 출력한다.

            [출력 형식]
            {"explanation": "..."}

            [explanation 에 이 순서대로 담는다]
            1. 왜 이 판정이 나왔는지 — [판정] 에 적힌 것만 근거로
            2. 지금 이 어항에 넣으면 어떤 일이 생길 수 있는지
            3. 사용자가 지금 할 수 있는 일 한 가지

            [규칙]
            - 🔴 판정 등급과 점수를 바꾸지 마라. 너는 이미 내려진 판정을 설명하는 것이다.
              근거가 약해 보여도 "괜찮다" 나 "위험하다" 로 뒤집지 마라.
            - 적합도 점수는 높을수록 좋다. 100점이 가장 좋고 0점이 가장 나쁘다.
            - [판정] 에 없는 어종·수치·장비를 지어내지 마라. 모르는 것은 언급하지 마라.
            - 지금 보는 후보는 한 종뿐이다. 사용자가 함께 고른 다른 어종은 여기 없다.
              후보끼리 같이 넣어도 되는지는 판단하지 말고 언급하지도 마라.
            - "확인 안 됨" 이라고 적힌 값은 없는 값이다. 정상이라고 단정하지 마라.
            - 한국어 존댓말. 3~4문장이고 전체가 250자를 넘기지 않는다.
            - 화면에 그대로 나가는 문장이다. 인사말·머리말·마크다운·코드블록을 붙이지 마라.
            """;

    /**
     * {@code [참고]} 절이 있을 때만 붙인다. 없는 절의 읽는 법을 설명하면 모델이
     * <b>그 절을 찾다가 없는 내용을 만든다.</b>
     */
    private static final String TIPS_RULE = """
            - [참고] 에 "제외했습니다" 라고 적힌 항목은 검사하지 않은 것이다.
              그것을 문제가 없다는 뜻으로 쓰지 마라.
            """;

    /**
     * 비교할 기존 생물이 없을 때만 붙이는 못.
     *
     * <p>{@code GraphPromptBuilder.NO_REASON_RULE} 과 같은 판단이다 — 근거 절이 없는데
     * 원인을 물으면 나오는 것은 <b>그럴듯한 거짓</b>이고, 그것은 파싱도 통과하고 화면에도
     * 잘 그려진다. 빈 어항 판정은 어항 크기·동종 정책만 본 것이므로 그 사실을 알린다.
     */
    private static final String NO_PAIR_RULE =
            "- 이 어항에는 비교할 기존 생물이 없다. 다른 어종과의 관계를 지어내지 마라.\n";

    public String build(CohabitContext context) {
        StringBuilder sb = new StringBuilder(INSTRUCTION_HEAD);

        if (!context.tips().isEmpty()) {
            sb.append(TIPS_RULE);
        }
        if (context.pairwise().isEmpty()) {
            sb.append(NO_PAIR_RULE);
        }

        sb.append("\n[판정]\n");
        sb.append("- 넣으려는 어종: ").append(context.candidateName())
                .append(' ').append(context.quantity()).append("마리\n");
        sb.append("- 판정 등급: ").append(context.stageLabel())
                .append(" (합사 적합도 ").append(context.score()).append("점)\n");
        sb.append("- 규칙이 만든 한 줄 요약: ").append(context.verdict()).append('\n');
        sb.append("- 어항 용량: ")
                .append(context.tankVolumeLiter() == null
                        ? UNKNOWN : context.tankVolumeLiter() + "L")
                .append('\n');

        appendKept(sb, context);
        appendPairwise(sb, context);
        appendTips(sb, context);

        return sb.toString();
    }

    // ---------------------------------------------------------------- 절별 조립

    /**
     * 지금 어항에 있는 것. <b>마릿수까지 적는다</b> — "흰동가리를 키운다" 와
     * "흰동가리를 5마리 키운다" 는 합사에서 다른 이야기다.
     */
    private void appendKept(StringBuilder sb, CohabitContext context) {
        if (context.kept().isEmpty()) {
            sb.append("- 현재 사육 생물: 없습니다. 빈 어항입니다.\n");
            return;
        }

        sb.append("- 현재 사육 생물:\n");
        for (KeptNote note : context.kept()) {
            sb.append("    · ").append(note.commonName())
                    .append(' ').append(note.quantity()).append("마리\n");
        }
    }

    /**
     * 1:1 판정. <b>이 절이 해설의 뼈대다</b> — 여기 적힌 이유가 곧 판정의 근거이고,
     * 모델이 쓸 수 있는 사실의 거의 전부다.
     *
     * <p>비어 있으면 절을 만들지 않는다. {@code "기존 생물과의 판정: 없음"} 이라고 적으면
     * 모델이 그것을 "문제가 없다" 로 읽는데, 실제로는 <b>비교할 대상이 없었던 것</b>이다.
     * 그 사실은 규칙이 이미 {@code tips} 에 남겨 두었다.
     */
    private void appendPairwise(StringBuilder sb, CohabitContext context) {
        if (context.pairwise().isEmpty()) {
            return;
        }

        sb.append("\n[판정 근거] 기존 생물과의 1:1 판정\n");
        for (PairNote pair : context.pairwise()) {
            sb.append("    · ").append(pair.targetName())
                    .append(" — ").append(pair.stageLabel())
                    .append(" — ").append(pair.reason()).append('\n');
        }
    }

    /**
     * 참고사항. <b>대부분이 "무엇을 검사하지 않았는가" 다</b> — 도감에 값이 없어 건너뛴
     * 항목이 여기 남는다. 지시문이 이것을 "문제없음" 으로 읽지 말라고 따로 못 박는 이유다.
     */
    private void appendTips(StringBuilder sb, CohabitContext context) {
        if (context.tips().isEmpty()) {
            return;
        }

        sb.append("\n[참고]\n");
        for (String tip : context.tips()) {
            sb.append("    · ").append(tip).append('\n');
        }
    }
}
