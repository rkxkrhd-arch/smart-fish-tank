package com.smartfishtank.ai.prompt;

import com.smartfishtank.ai.prompt.GraphContext.AlertFlow;
import com.smartfishtank.ai.prompt.GraphContext.AlertNote;
import com.smartfishtank.ai.prompt.GraphContext.Profile;
import com.smartfishtank.ai.prompt.GraphContext.SpeciesNote;
import org.springframework.stereotype.Component;

/**
 * {@link GraphContext} → 그래프 카드용 지시문. <b>순수 함수다.</b>
 *
 * <h2>알림 리포트와 다른 것 — 여기엔 대개 사건이 없다</h2>
 *
 * {@link ReportPromptBuilder} 는 "방금 이 알림이 왜 떴는가" 를 설명한다. 이쪽은 설명할
 * 사건이 <b>있을 때도 없을 때도</b> 있고, 대부분은 없다. 그래서 같은 지시문을 재사용하지 않는다 —
 * 원인·전망을 물으면 모델은 아무 일도 없는 구간에서 <b>없는 이상을 만들어낸다.</b>
 *
 * <h2>🔴 원인은 조건부로만 묻는다 (2026-08-04 관제탑 결정)</h2>
 *
 * <pre>
 * alerts 비었음   상태 · 추이 · 사육팁          지시문에 "원인" 을 <b>아예 넣지 않는다</b>
 * alerts 있음     상태 · 이유 · 추이 · 사육팁    [알림] 절이 근거가 된다
 * </pre>
 *
 * 근거를 주지 않고 원인을 물으면 나오는 것은 <b>그럴듯한 거짓</b>이고, 그것은 파싱도 통과하고
 * 화면에도 잘 그려져서 아무도 눈치채지 못한다. 상세한 판단 근거는 {@link AlertNote} javadoc 에 있다.
 *
 * <h2>출력이 한 필드다</h2>
 *
 * 화면의 {@code AiSummaryCard} 는 문자열 하나를 받아 다섯 줄까지만 그린다
 * ({@code components/graph/ai-summary-card.tsx:17} {@code numberOfLines={5}}).
 * 권장 조치를 따로 받아봐야 그릴 자리가 없고, 토큰만 더 태운다.
 *
 * <h2>표본이 0인 경우는 여기 오지 않는다</h2>
 *
 * 호출부가 {@code sampleCount == 0} 이면 모델을 부르지 않고 {@link NoDataMessages} 로 끝낸다.
 * 그래서 이 지시문은 <b>데이터가 있다</b>고 전제하고 쓰여 있다.
 *
 * <h2>🔴 문자열 조립 주의 — 텍스트 블록은 줄 끝 공백을 지운다</h2>
 *
 * 이 저장소에서 {@code """ ... AND """ + X} 가 {@code "ANDNOT"} 이 되어 500 이 난 전례가 있다
 * ({@code -244} 핫픽스 {@code !69}). 그래서 여기서는 <b>텍스트 블록을 이어 붙이지 않고</b>
 * 줄 단위로 완결된 조각만 {@code append} 한다. 조각마다 끝에 개행이 들어 있다.
 */
@Component
public class GraphPromptBuilder {

    /**
     * 지시문 버전. {@link ReportPromptBuilder#VERSION} 과 같은 목적이다.
     *
     * <p>{@code p2} 로 올렸다 — 조건부 원인 절과 어종 절 축약으로 <b>같은 입력에 다른 문장</b>이
     * 나오게 됐다. 버전을 그대로 두면 나중에 "왜 문체가 바뀌었나" 를 추적할 수 없다.
     *
     * <p>{@code p3} 으로 올렸다({@code S15P11E205-274}) — 원본 24시간 특징
     * ({@link GraphContext.Profile})과 급여 기록({@link GraphContext.Feeding})이 실리면서
     * <b>같은 구간에 훨씬 구체적인 문장</b>이 나온다. 추이 칸도 10칸에서 24칸으로 늘었다
     * ({@code GraphAiSummaryService}). 세 변화가 한 티켓이라 버전 하나로 묶는다.
     */
    public static final String VERSION = "graph-p3";

    private static final String UNKNOWN = "확인 안 됨";

    /**
     * 등급형의 "이상 없음" 등급 이름.
     *
     * <p>{@code GraphAiContextFactory.levelLabel} 이 {@code AmmoniaLevel.SAFE} 에 붙이는 글자와
     * <b>같아야 한다.</b> 두 곳이 갈리면 이 비교가 조용히 실패해 "정상" 에도 시각이 붙는다.
     */
    private static final String NORMAL_LEVEL = "정상";

    /** 알림이 있어도 없어도 같은 앞부분. 마지막 항목이 "상태" 다. */
    private static final String INSTRUCTION_HEAD = """
            너는 해수 어항을 돌보는 사람을 돕는 도우미다.
            아래 [입력] 은 어항 그래프 화면이 지금 보여주는 한 지표의 구간 통계다.
            이것을 읽고 JSON 객체 하나만 출력한다.

            [출력 형식]
            {"summary": "..."}

            [summary 에 담는다]
            - 지금 상태가 이 어항의 생물에게 괜찮은지
            """;

    /**
     * 🔴 <b>알림이 있을 때만</b> 끼운다. 이 한 줄이 근거 없는 추측과 근거 있는 설명을 가른다.
     *
     * <p>[알림] 절을 명시적으로 가리키는 이유 — "왜 그랬는지 설명해라" 로만 쓰면 모델이
     * 계절·환수·먹이 같은 <b>입력에 없는 원인</b>을 끌어온다.
     */
    private static final String REASON_ITEM = "- [알림] 에 적힌 것을 근거로, 값이 왜 벗어났는지\n";

    /**
     * 🔴 <b>급여 기록이 있을 때만</b> 끼운다({@code S15P11E205-274}).
     *
     * <p>"보이면 그것만" 이라고 못 박는 이유 — 급여 시각을 주고 관계를 물으면 모델은
     * <b>관계가 없을 때도 만들어낸다</b>. 프롬프트에 나란히 놓인 두 사실은 관련 있는 것으로
     * 읽히기 때문이다. 활동량이 급여와 무관하게 평탄했다면 그것도 정상이고, 그때는
     * 급여를 아예 언급하지 않는 편이 맞다.
     *
     * <p>{@link #REASON_ITEM} 과 같은 구조다 — 근거가 있을 때만 묻는다.
     */
    private static final String FEEDING_ITEM =
            "- [급여] 시각과 값의 움직임 사이에 관계가 보이면 그것만. 없으면 언급하지 마라\n";

    /** 알림이 있어도 없어도 같은 뒷부분. 추이 → 사육팁 순서다. */
    private static final String INSTRUCTION_TAIL = """
            - 이 구간에서 값이 어떻게 움직였는지
            - 이 생물들을 돌보는 데 도움이 될 한 가지

            [규칙]
            - 한국어 존댓말. 3~4문장이고 전체가 200자를 넘기지 않는다.
            - [입력] 에 없는 수치·어종·장비를 지어내지 마라. 모르는 것은 언급하지 마라.
            - 단위를 바꾸지 마라. 염도는 ppt 이고 수온은 섭씨다.
            - 값이 정상 범위 안이면 그렇다고 말해라. 없는 이상을 만들지 마라.
            - "확인 안 됨" 이라고 적힌 값은 없는 값이다. 정상이라고 단정하지 마라.
            - 모든 시각은 한국 시각이다. 시간대를 바꿔 말하지 마라.
            - 괄호 안의 시각은 그 값이 관측된 시각이다. 다른 값의 시각으로 옮겨 쓰지 마라.
            - 체류 시간·변동폭·변화량은 이미 계산된 값이다. 다시 계산하거나 단위를 바꾸지 마라.
            - 마지막 수신이 오래됐으면 지금 상태가 아니라 그때까지의 기록이라고 밝혀라.
            - 화면에 그대로 나가는 문장이다. 인사말·머리말·마크다운·코드블록을 붙이지 마라.
            """;

    /** 알림이 없을 때만 붙는 못. 있을 때 붙이면 {@link #REASON_ITEM} 과 정면으로 모순된다. */
    private static final String NO_REASON_RULE =
            "- 이 구간에 알림이 없었다. 원인을 추측하지 말고, 값의 움직임만 설명해라.\n";

    /**
     * 알림은 없지만 <b>급여 기록은 있는</b> 경우의 못 ({@code S15P11E205-274}).
     *
     * <h2>🔴 {@link #NO_REASON_RULE} 을 그대로 쓰면 지시문이 자기모순이 된다</h2>
     *
     * {@link #FEEDING_ITEM} 이 "급여와 값의 관계를 말하라" 고 하는데 같은 지시문 아래에서
     * "원인을 추측하지 말라" 고 하면, 모델은 둘 중 하나를 임의로 고른다. 실측 프롬프트에서
     * 두 줄이 나란히 나온 것을 보고 고쳤다.
     *
     * <p>해결은 금지의 <b>범위를 좁히는 것</b>이다 — 급여는 실제로 근거가 있으므로 허용하고,
     * 그 밖의 원인(계절·환수·장비)만 계속 막는다. 알림이 있을 때 {@link #REASON_ITEM} 이
     * {@code [알림]} 절을 명시적으로 가리키는 것과 같은 구조다.
     */
    private static final String FEEDING_ONLY_REASON_RULE =
            "- 이 구간에 알림이 없었다. [급여] 에 적힌 것 말고는 원인을 추측하지 마라.\n";

    /**
     * 🔴 결측 구간이 있을 때만 붙는 못.
     *
     * <p>이게 없으면 모델은 12시간만 관측된 창을 <b>온전한 하루</b>로 설명한다. 평균·체류
     * 시간의 분모가 24시간이 아니라는 사실은 "수신이 끊긴 구간" 줄에 있지만, 그 줄을 보고도
     * 통계를 그대로 하루의 것으로 쓰는 일이 잦다 — 그래서 규칙으로 한 번 더 못 박는다.
     */
    private static final String GAP_RULE =
            "- 수신이 끊긴 구간이 있다. 통계는 그 시간을 뺀 관측분이니 24시간 전체로 단정하지 마라.\n";

    public String build(GraphContext context) {
        boolean hasAlerts = context.hasAlerts();
        boolean hasFeeding = context.hasFeeding();
        boolean hasGaps = context.profile() != null && !context.profile().gaps().isEmpty();

        StringBuilder sb = new StringBuilder(INSTRUCTION_HEAD);
        if (hasAlerts) {
            sb.append(REASON_ITEM);
        }
        if (hasFeeding) {
            sb.append(FEEDING_ITEM);
        }
        sb.append(INSTRUCTION_TAIL);
        if (!hasAlerts) {
            // 급여 기록이 있으면 그것만 예외로 둔다 — 근거는 FEEDING_ONLY_REASON_RULE javadoc.
            sb.append(hasFeeding ? FEEDING_ONLY_REASON_RULE : NO_REASON_RULE);
        }
        if (hasGaps) {
            sb.append(GAP_RULE);
        }

        sb.append("\n[입력]\n");
        sb.append("- 지표: ").append(context.metricLabel()).append('\n');
        sb.append("- 요약 구간: 최근 24시간\n");
        sb.append("- 표본 수: ").append(context.sampleCount()).append("건\n");

        appendStats(sb, context);
        appendNormalRange(sb, context);
        appendProfile(sb, context);
        appendLastReceivedAt(sb, context);
        appendGaps(sb, context);
        appendTrend(sb, context);
        appendSpecies(sb, context);
        appendFeeding(sb, context);
        appendAlerts(sb, context);

        return sb.toString();
    }

    // ---------------------------------------------------------------- 절별 조립

    /**
     * 연속형과 등급형은 채워지는 칸이 다르다. 암모니아는 평균이 물리적으로 무의미해
     * ({@code GraphMetric.ValueKind.LEVEL}) 최고 등급과 이탈 횟수만 온다.
     *
     * <p>{@code null} 인 칸을 억지로 적지 않는다 — {@code "평균: null"} 을 보면 모델은
     * 그 자리를 상상해서 채운다.
     */
    private void appendStats(StringBuilder sb, GraphContext context) {
        String unit = context.unit();
        Profile profile = context.profile();

        if (context.worstLevel() != null) {
            sb.append("- 24시간 최고 등급: ").append(context.worstLevel());
            // 최고 등급이 <b>처음</b> 나온 시각. 등급형에는 "최저" 가 없어 이 한쪽만 붙는다.
            //
            // 🔴 최고 등급이 "정상" 이면 시각을 붙이지 않는다. 그때 그 값은 <b>창의 첫 표본
            //    시각</b>일 뿐인데("가장 큰 값이 처음 나온 때" = 0이 처음 나온 때), 괄호에 넣으면
            //    모델이 그것을 사건으로 읽어 "00:00에 정상 등급이 관측되었습니다" 같은
            //    아무 의미 없는 문장을 쓴다. 나빠진 적이 없다는 사실에는 시각이 없다.
            if (!NORMAL_LEVEL.equals(context.worstLevel())) {
                appendAt(sb, profile == null ? null : profile.maxAt());
            }
            sb.append('\n');
            // 🔴 이탈 횟수는 데이터가 없을 때 0 이 아니라 null 이다. 그 구분을 문장에서도 지킨다.
            //    0 이라고 적으면 모델이 "한 번도 벗어나지 않았습니다" 라고 안심시키는데,
            //    실제로는 측정 자체가 없었던 것일 수 있다.
            sb.append("- 24시간 정상 이탈 횟수: ")
                    .append(context.abnormalCount() == null ? UNKNOWN : context.abnormalCount() + "회")
                    .append('\n');
            return;
        }

        // 🔴 값 뒤에 관측 시각을 괄호로 붙인다 (S15P11E205-274). 이것이 없으면 모델은
        //    "26.4℃까지 올랐다" 까지만 쓸 수 있고, 사용자가 그래프에서 찾는 정보는
        //    "그게 언제였나" 다. 요약이 늘 그래프보다 빈약했던 이유가 이 한 조각이었다.
        sb.append("- 24시간 최고: ").append(PromptUnits.withUnit(context.max(), unit));
        appendAt(sb, profile == null ? null : profile.maxAt());
        sb.append('\n');

        // 🔴 평균이 <b>구조적으로 없는</b> 지표가 있다 — 계단형 염도
        //    ({@code GraphMetric.ValueKind.STEP}). 접점 두 개에서 역산해 값이 셋뿐이라
        //    그 평균은 관측된 적 없는 중간값이고, 서버가 아예 싣지 않는다.
        //    "평균: 알 수 없음" 으로 적으면 최고·최저는 있는데 평균만 없는 모양이 되어
        //    모델이 <b>센서 일부가 고장났다</b>고 설명한다. 줄을 통째로 뺀다 —
        //    이 메서드의 원칙("null 인 칸을 억지로 적지 않는다")과 같은 판단이다.
        if (context.avg() != null) {
            sb.append("- 24시간 평균: ").append(PromptUnits.withUnit(context.avg(), unit)).append('\n');
        }

        sb.append("- 24시간 최저: ").append(PromptUnits.withUnit(context.min(), unit));
        appendAt(sb, profile == null ? null : profile.minAt());
        sb.append('\n');
    }

    /**
     * {@code " (08-05 14:32)"}. 시각이 없으면 아무것도 붙이지 않는다.
     *
     * <p>🔴 <b>{@code "(확인 안 됨)"} 으로 적지 않는다.</b> 값은 있는데 시각만 모르는 상태는
     * 없다 — 특징 추출이 실패했거나 그 지표에 그 시각이 의미가 없는 경우뿐이고, 둘 다
     * 모델에게 알릴 일이 아니다. 괄호에 "확인 안 됨" 이 들어가면 모델이 <b>측정이 불완전했다</b>고
     * 설명한다.
     */
    private void appendAt(StringBuilder sb, String at) {
        if (at != null && !at.isBlank()) {
            sb.append(" (").append(at).append(')');
        }
    }

    /**
     * 도감 교집합 한 줄. <b>어종마다 반복하지 않는다</b>({@link SpeciesNote} javadoc 의 실측 근거).
     *
     * <p>이 줄이 없으면 모델이 "괜찮은지" 를 판단할 기준을 <b>자기 사전지식에서 지어낸다.</b>
     * 흰동가리처럼 유명한 종은 우연히 맞지만, 덜 알려진 종에서는 조용히 틀린다.
     *
     * <p>암모니아·활동량은 도감에 범위가 없어 {@code null} 이고, 그래서 이 줄이 안 나간다 —
     * 없는 기준을 "확인 안 됨" 으로 적으면 모델이 그것을 <b>이상 신호</b>로 읽는다.
     */
    private void appendNormalRange(StringBuilder sb, GraphContext context) {
        if (context.normalMin() == null || context.normalMax() == null) {
            return;
        }
        sb.append("- 이 어항 어종의 공통 적정 범위: ")
                .append(PromptUnits.withUnit(context.normalMin() + " ~ " + context.normalMax(),
                        context.unit()))
                .append('\n');
    }

    /**
     * 원본 24시간에서 뽑은 <b>파생 특징</b>들 (S15P11E205-274).
     *
     * <p>사용자 요구는 "{@code sensor_reading} 24시간을 다 들고 가서 분석" 이었다. 원본을
     * 그대로 실을 수 없는 이유(17,280행 ≈ 26만 토큰)는 {@code RawProfile} javadoc 에 있고,
     * <b>이 절이 그 요구의 실현</b>이다 — 읽은 범위는 24시간 전부이고 센 주체가 SQL 이다.
     *
     * <h2>없는 칸은 줄을 만들지 않는다</h2>
     *
     * {@link #appendNormalRange} 와 같은 규율이다. 특히 체류 시간은 <b>0 을 적으면 안 된다</b> —
     * {@code "상한 초과 0분"} 을 보면 모델이 그 문구를 인용하는데, 벗어난 적이 없다는 사실은
     * 통계와 적정 범위 줄에서 이미 읽힌다.
     *
     * <p>순서는 <b>덜 흔한 것이 뒤</b>다. 상태별 체류·이탈 시각·야간 대비는 특정 지표에만
     * 나오므로 앞에 두면 지표마다 줄 위치가 흔들리고, 그러면 프롬프트를 눈으로 비교하기 어렵다.
     */
    private void appendProfile(StringBuilder sb, GraphContext context) {
        Profile profile = context.profile();
        if (profile == null) {
            return;
        }
        String unit = context.unit();

        if (profile.aboveBand() != null) {
            sb.append("- 적정 상한을 넘어 있던 시간: ").append(profile.aboveBand()).append('\n');
        }
        if (profile.belowBand() != null) {
            sb.append("- 적정 하한에 못 미친 시간: ").append(profile.belowBand()).append('\n');
        }
        if (profile.steepest() != null) {
            sb.append("- 가장 급했던 변화(15분): ").append(profile.steepest().at()).append(' ')
                    .append(PromptUnits.withUnit(profile.steepest().delta(), unit)).append('\n');
        }
        if (profile.spread() != null) {
            sb.append("- 변동폭(표준편차): ")
                    .append(PromptUnits.withUnit(profile.spread(), unit)).append('\n');
        }
        if (!profile.stateDwell().isEmpty()) {
            sb.append("- 상태별 체류 시간: ").append(String.join(" · ", profile.stateDwell()))
                    .append('\n');
        }
        if (!profile.escapes().isEmpty()) {
            // 횟수는 위의 "정상 이탈 횟수" 가 말한다. 이쪽은 언제인지다 —
            // 그게 있어야 급여 시각과 나란히 놓고 읽을 수 있다.
            sb.append("- 정상을 벗어난 시각: ").append(String.join(" · ", profile.escapes()))
                    .append('\n');
        }
        if (profile.dayNight() != null) {
            sb.append("- ").append(profile.dayNight()).append('\n');
        }
    }

    /**
     * 수신이 끊겼던 구간들.
     *
     * <p>🔴 <b>마지막 수신 시각 바로 다음에 둔다.</b> 둘은 같은 종류의 사실이고
     * ("데이터가 온전한가"), 떨어뜨려 놓으면 모델이 하나만 반영한다.
     *
     * <p>{@link #appendLastReceivedAt} 이 <b>창의 끝</b>에서 끊긴 것을 말하고, 이 줄은
     * <b>중간에 뚫린 구멍</b>을 말한다. 전자만으로는 12시간 비었다가 방금 돌아온 어항과
     * 24시간 온전한 어항이 구별되지 않는다.
     */
    private void appendGaps(StringBuilder sb, GraphContext context) {
        Profile profile = context.profile();
        if (profile == null || profile.gaps().isEmpty()) {
            return;
        }
        sb.append("- 수신이 끊긴 구간: ").append(String.join(" · ", profile.gaps())).append('\n');
    }

    /**
     * 최근 24시간 급여 기록 (S15P11E205-274). <b>기록이 있을 때만</b> 절을 만든다.
     *
     * <h2>왜 이 절이 요약을 바꾸는가</h2>
     *
     * 급여는 어항에서 <b>사람이 일으키는 거의 유일한 사건</b>이다. 이 절이 없으면 활동량이
     * 오른 이유를 설명할 근거가 아예 없어서, 지금까지 지시문은 <b>먹이를 원인으로 끌어오는
     * 것을 금지</b>해 왔다({@link #REASON_ITEM} javadoc 의 "계절·환수·먹이"). 근거가 생겼으니
     * 그 금지가 이 지표에서만 풀린다.
     *
     * <h2>🔴 예약 시각만으로는 절을 만들지 않는다</h2>
     *
     * {@code GraphContext.Feeding} javadoc 의 근거 그대로다 — {@code -271} 이전 급여는
     * 기록이 없어서 "기록 0건" 과 "급여 안 함" 을 구별할 수 없다. 조립부가 그 판단을 이미
     * 했으므로 여기서는 {@code null} 여부만 본다.
     *
     * <p>예약 줄이 <b>맨 아래</b>인 것은 그것이 사건이 아니라 배경이기 때문이다.
     * 자동 급여가 꺼져 있으면 그 사실도 적는다 — 안 적으면 모델이 예약 시각에 급여가
     * 있었다고 읽는다.
     */
    private void appendFeeding(StringBuilder sb, GraphContext context) {
        if (!context.hasFeeding()) {
            return;
        }
        GraphContext.Feeding feeding = context.feeding();

        sb.append("\n[급여] 최근 24시간 사료 급여 기록\n");
        for (GraphContext.Feeding.Event event : feeding.events()) {
            sb.append("    · ").append(event.at())
                    .append(event.success() ? " 급여 완료" : " 급여 실패")
                    .append('\n');
        }

        if (!feeding.schedule().isEmpty()) {
            sb.append("- 저장된 예약 시각: ").append(String.join(" · ", feeding.schedule()));
            if (Boolean.FALSE.equals(feeding.autoOn())) {
                // 🔴 이 괄호가 없으면 모델이 예약 시각을 실제 급여로 읽는다.
                sb.append(" (자동 급여가 꺼져 있어 이 시각에는 급여되지 않는다)");
            }
            sb.append('\n');
        }
    }

    /**
     * 마지막 수신 시각.
     *
     * <p>🔴 <b>이게 없으면 죽은 센서를 현재 상태로 설명한다.</b> 2026-08-03 22:07 KST 부터
     * 브로커가 내려가 새 값이 들어오지 않는데, 24시간 통계만 주면 모델은 그것을 <b>지금</b>
     * 이라고 쓴다. 값이 정상 범위였다면 "현재 안정적입니다" 가 되는데, 실제로는 아무도 어항을
     * 보고 있지 않은 상태다.
     */
    private void appendLastReceivedAt(StringBuilder sb, GraphContext context) {
        sb.append("- 마지막 수신 시각: ")
                .append(context.lastReceivedAt() == null ? UNKNOWN : context.lastReceivedAt())
                .append('\n');
    }

    /**
     * 화면에 그려지는 버킷들.
     *
     * <p>이게 있어야 요약이 <b>사용자가 지금 보는 그림</b>과 맞는다. 24시간 통계만 주면
     * 시간/일 토글을 바꿔도 같은 문장이 나온다.
     */
    private void appendTrend(StringBuilder sb, GraphContext context) {
        if (context.trend().isEmpty()) {
            sb.append("- 화면 구간 추이: ").append(UNKNOWN).append('\n');
            return;
        }

        sb.append("- 화면 구간(").append(intervalLabel(context.interval())).append(") 추이:\n");
        for (GraphContext.TrendPoint point : context.trend()) {
            sb.append("    · ").append(point.at()).append(" — ")
                    .append(PromptUnits.withUnit(point.value(), context.unit())).append('\n');
        }
    }

    /** 종별로 실제 다른 것만 싣는다 — 이름·수량·성향·사육 메모. 범위는 위의 교집합 한 줄이 맡는다. */
    private void appendSpecies(StringBuilder sb, GraphContext context) {
        if (context.species().isEmpty()) {
            sb.append("- 사육 생물: 등록된 생물이 없습니다. 특정 어종을 가정하지 마세요.\n");
            return;
        }

        sb.append("- 사육 생물:\n");
        for (SpeciesNote species : context.species()) {
            sb.append("    · ").append(species.commonName());
            if (species.quantity() != null) {
                sb.append(' ').append(species.quantity()).append("마리");
            }
            if (species.aggression() != null) {
                sb.append(" — 성향: ").append(species.aggression());
            }
            if (species.careNote() != null && !species.careNote().isBlank()) {
                sb.append(" — 사육 메모: ").append(species.careNote());
            }
            sb.append('\n');
        }
    }

    /**
     * 등급 변화 흐름. <b>없으면 절 자체를 만들지 않는다.</b>
     *
     * <p>{@code "이 구간의 알림: 0건"} 처럼 적지 않는 이유가 두 가지다. 첫째로 지시문에서
     * 원인을 묻지 않기로 했으니 근거 절이 있을 이유가 없다. 둘째로 <b>"0건" 이라는 글자가
     * 문장에 새어 나온다</b> — 모델이 "알림 0건으로 안정적입니다" 라고 쓰는데, 알림이 없는 것은
     * 센서가 조용한 것과 구분되지 않는다({@code abnormalCount} 를 {@code null} 로 두는 것과 같은 판단).
     *
     * <h2>줄 수가 고정이다</h2>
     *
     * 전이가 3건이든 50건이든 이 절은 최대 6줄이다. 근거는 {@link AlertFlow} javadoc —
     * 전이를 다 실으면 토큰의 대부분이 목록이 되고, 최신 N건만 남기면 "언제 나빠지기
     * 시작했나" 가 버려진다.
     */
    private void appendAlerts(StringBuilder sb, GraphContext context) {
        if (!context.hasAlerts()) {
            return;
        }
        AlertFlow flow = context.alerts();

        sb.append("\n[알림] 최근 24시간 이 지표의 등급 변화\n");

        // 3건 이하면 접을 것이 없다. 횟수·첫 전이 줄이 오히려 같은 내용을 두 번 말한다.
        if (flow.total() > 3) {
            sb.append("- 등급이 바뀐 횟수: ").append(flow.total()).append("회");
            if (flow.truncated()) {
                // 🔴 조용히 자르지 않는다. 이 표시가 없으면 모델이 상한값을 실제 횟수로 단정한다.
                sb.append(" 이상(측정 상한에 걸려 더 있었을 수 있음)");
            }
            if (!flow.stageCounts().isEmpty()) {
                sb.append(" — ").append(joinCounts(flow.stageCounts()));
            }
            sb.append('\n');

            if (flow.first() != null) {
                sb.append("- 처음 바뀐 시점: ");
                appendNote(sb, flow.first(), context.unit());
            }
        }

        sb.append(flow.total() > 3 ? "- 최근 변화:\n" : "");
        for (AlertNote alert : flow.recent()) {
            sb.append("    · ");
            appendNote(sb, alert, context.unit());
        }
    }

    /** {@code "08-03 20:55 — 위험 · 상한 초과 · 28.06 ℃"} + 개행. */
    private void appendNote(StringBuilder sb, AlertNote alert, String unit) {
        sb.append(alert.at()).append(" — ").append(alert.stage());
        if (alert.direction() != null) {
            sb.append(" · ").append(alert.direction());
        }
        if (alert.value() != null) {
            sb.append(" · ").append(PromptUnits.withUnit(alert.value(), unit));
        }
        sb.append('\n');
    }

    /**
     * {@code "위험 16회 · 주의 6회 · 정상 복귀 16회"}.
     *
     * <p>맵의 순서를 그대로 따른다 — 조립부가 위험도 순으로 넣어 두었고, 그 순서가 모델이
     * 심각도를 읽는 순서다. 알파벳 순으로 재정렬하면 "정상" 이 맨 앞에 온다.
     */
    private String joinCounts(java.util.Map<String, Integer> stageCounts) {
        StringBuilder sb = new StringBuilder();
        stageCounts.forEach((stage, count) -> {
            if (!sb.isEmpty()) {
                sb.append(" · ");
            }
            sb.append(stage).append(' ').append(count).append('회');
        });
        return sb.toString();
    }

    // ---------------------------------------------------------------- 표기

    /** {@code HOUR} 는 한 칸이 1시간, {@code DAY} 는 하루다. 모델에게 영문 enum 을 보내지 않는다. */
    private String intervalLabel(String interval) {
        return "DAY".equals(interval) ? "하루 단위" : "1시간 단위";
    }
}
