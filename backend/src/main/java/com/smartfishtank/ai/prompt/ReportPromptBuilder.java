package com.smartfishtank.ai.prompt;

import com.smartfishtank.ai.prompt.ReportContext.ReadingFacts;
import com.smartfishtank.ai.prompt.ReportContext.SpeciesFacts;
import org.springframework.stereotype.Component;

/**
 * {@link ReportContext} → 모델에게 보낼 지시문 한 덩어리. <b>순수 함수다.</b>
 *
 * <h2>왜 {@code application.yml} 이 아니라 Java 상수인가</h2>
 *
 * {@code application.yml} 은 {@code -42} 가 100% 소유하고 <i>"외부 의존 값은 {@code ${ENV:기본값}}
 * 형태로만"</i> 이라고 파일 첫머리에 못 박혀 있다. 여러 줄 한국어 지시문은 규칙 위반이다.
 * 더 중요한 이유는 <b>테스트를 통과하지 않은 문장이 사용자에게 나가면 안 된다</b>는 것이다 —
 * 설정 파일에 두면 아무도 모르게 바뀌고, 바뀐 문장의 결과는 화면에서야 드러난다.
 *
 * <h2>사용자가 요구한 넷을 두 필드에 나눠 담는다</h2>
 *
 * <pre>
 * analysis         ① 왜 그렇게 되었나  ② 무엇이 문제인가  ③ 유지되면 어떻게 되나
 * recommendations  ④ 어떻게 해야 하나
 * </pre>
 *
 * 한 번의 호출로 넷을 다 받는다. 나눠 부르면 크레딧이 배로 들고, 그보다 나쁜 것은
 * <b>두 산출물이 서로 어긋나는 것</b>이다 — 해설은 조명을 원인으로 지목했는데 조치는
 * 환수를 권하는 식이다.
 *
 * <h2>🔴 알림 문구를 입력에 넣지 않는다 (2026-08-03 관제탑 확정)</h2>
 *
 * {@code alert.message} 는 {@code S15P11E205-241} 이 전이 기반으로 전면 개편한다. 문구에
 * 기대면 그때 <b>예외 없이 조용히</b> 결과만 나빠진다. 대신 {@code stage}·{@code direction}·
 * {@code measuredValue}·판정 구간을 구조화해서 준다 — 이 넷은 -241 이 바꾸지 않는다.
 */
@Component
public class ReportPromptBuilder {

    /**
     * 지시문 버전. 문장을 고치면 올린다.
     *
     * <p>{@code ai_report.model} 에 모델명과 함께 적어 둔다. 나중에 "왜 이 리포트만 이상한가" 를
     * 볼 때, 모델이 바뀐 것인지 <b>우리 지시문이 바뀐 것인지</b>를 구분할 유일한 단서다.
     */
    public static final String VERSION = "report-p1";

    private static final String INSTRUCTION = """
            너는 해수 어항을 돌보는 사람을 돕는 도우미다.
            아래 [입력] 은 방금 발생한 수질 알림 한 건과 그 시점 어항의 상태다.
            이것을 읽고 JSON 객체 하나만 출력한다.

            [출력 형식]
            {"analysis": "...", "recommendations": ["...", "..."]}

            [analysis 에 이 순서대로 담는다]
            1. 왜 이렇게 되었는지 — 이 값이 이렇게 움직인 가능한 원인
            2. 지금 무엇이 문제인지 — 이 어항의 생물에게 어떤 영향인지
            3. 이 상태가 유지되면 어떻게 되는지 — 시간이 지났을 때의 결과

            [recommendations 에 담는다]
            4. 사용자가 지금 할 수 있는 조치 — 짧은 문장 2~3개

            [규칙]
            - 한국어 존댓말. analysis 는 3~5문장이고 한 문장은 60자를 넘기지 않는다.
            - [입력] 에 없는 수치·어종·장비를 지어내지 마라. 모르는 것은 언급하지 마라.
            - 단위를 바꾸지 마라. 염도는 ppt 이고 수온은 섭씨다.
            - "확인 안 됨" 이라고 적힌 값은 <b>없는 값</b>이다. 정상이라고 단정하지 마라.
            - 화면에 그대로 나가는 문장이다. 인사말·머리말·마크다운·코드블록을 붙이지 마라.
            """;

    /** 값이 없는 자리에 넣는 말. 빈칸으로 두면 모델이 그 자리를 상상해서 채운다. */
    private static final String UNKNOWN = "확인 안 됨";

    public String build(ReportContext context) {
        StringBuilder sb = new StringBuilder(INSTRUCTION);

        sb.append("\n[입력]\n");
        appendAlert(sb, context);
        appendSpecies(sb, context);
        appendCurrent(sb, context);

        return sb.toString();
    }

    // ---------------------------------------------------------------- 절별 조립

    private void appendAlert(StringBuilder sb, ReportContext context) {
        ReportContext.AlertFacts alert = context.alert();

        sb.append("- 알림 센서: ").append(blankTo(alert.sensorLabel(), UNKNOWN)).append('\n');
        sb.append("- 판정 등급: ").append(blankTo(alert.stage(), UNKNOWN))
                .append(" (심각도 ").append(blankTo(alert.severity(), UNKNOWN)).append(")\n");

        // 방향은 있을 때만 적는다. "방향: 없음" 은 모델에게 아무 정보가 아니면서
        // 문장 하나를 차지해, 정말 중요한 줄(측정값·구간)의 비중을 떨어뜨린다.
        if (alert.direction() != null && !alert.direction().isBlank()) {
            sb.append("- 벗어난 방향: ")
                    .append("UP".equals(alert.direction()) ? "정상 범위보다 높음" : "정상 범위보다 낮음")
                    .append('\n');
        }

        sb.append("- 판정 시점 측정값: ")
                .append(PromptUnits.withUnit(alert.value(), alert.unit())).append('\n');
        sb.append("- 이 어항의 정상 범위: ").append(range(alert.normalMin(), alert.normalMax(), alert.unit()))
                .append('\n');
        sb.append("- 주의 범위(이 밖은 위험): ").append(range(alert.warnMin(), alert.warnMax(), alert.unit()))
                .append('\n');
        sb.append("- 발생 후 경과: ").append(alert.elapsedMinutes()).append("분\n");
        sb.append("- 최근 24시간 같은 센서 알림 횟수: ").append(context.alertCount24h()).append("회\n");
    }

    private void appendSpecies(StringBuilder sb, ReportContext context) {
        if (context.species().isEmpty()) {
            // 어종이 없으면 판정 구간도 없다. 그 사실을 감추면 모델이 일반론으로 답하면서도
            // 마치 이 어항을 아는 것처럼 쓴다.
            sb.append("- 사육 생물: 등록된 생물이 없습니다. 특정 어종을 가정하지 마세요.\n");
            return;
        }

        sb.append("- 사육 생물:\n");
        for (SpeciesFacts species : context.species()) {
            sb.append("    · ").append(species.commonName());
            if (species.quantity() != null) {
                sb.append(' ').append(species.quantity()).append("마리");
            }
            sb.append(" — 적정 수온 ").append(range(species.tempMin(), species.tempMax(), "℃"));
            sb.append(", 적정 pH ").append(range(species.phMin(), species.phMax(), ""));
            sb.append(", 적정 염도 ")
                    .append(range(species.salinityMinPpt(), species.salinityMaxPpt(),
                            PromptUnits.SALINITY_UNIT));
            sb.append('\n');
        }
    }

    private void appendCurrent(StringBuilder sb, ReportContext context) {
        if (context.current().isEmpty()) {
            sb.append("- 현재 수질: 확인 안 됨\n");
            return;
        }

        sb.append("- 현재 수질:\n");
        for (ReadingFacts reading : context.current()) {
            sb.append("    · ").append(reading.sensorLabel()).append(' ')
                    .append(PromptUnits.withUnit(reading.value(), reading.unit()));

            // 🔴 낡은 값에는 반드시 꼬리표를 단다. 이 한 줄이 없으면 모델은 기기가 죽어
            //    3시간 전에 멈춘 값을 "현재 정상" 이라고 설명한다. 사용자에게는 그게
            //    가장 위험한 거짓말이다 — 확인하러 들어왔는데 안심하고 나간다.
            if (reading.stale()) {
                sb.append(" (").append(reading.ageSeconds()).append("초 전 값이라 현재 상태가 아닙니다)");
            }
            sb.append('\n');
        }
    }

    // ---------------------------------------------------------------- 표기

    /** {@code "24.0 ~ 26.0 ℃"}. 한쪽이라도 없으면 구간이 성립하지 않으므로 통째로 모른다고 적는다. */
    private String range(String min, String max, String unit) {
        if (min == null || max == null || min.isBlank() || max.isBlank()) {
            return UNKNOWN;
        }
        return PromptUnits.withUnit(min + " ~ " + max, unit);
    }

    private String blankTo(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }
}
