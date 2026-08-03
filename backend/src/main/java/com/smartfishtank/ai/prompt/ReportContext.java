package com.smartfishtank.ai.prompt;

import java.util.List;

/**
 * 알림 리포트를 만들 때 모델에게 준 <b>입력 스냅샷</b>. 그대로 {@code ai_report.input_context} 에 얼린다.
 *
 * <h2>왜 얼리나</h2>
 *
 * 리포트를 나중에 다시 읽을 때 <b>왜 그런 해설이 나왔는지</b>를 재현할 수 있어야 한다.
 * 그때 다시 계산하면 값이 이미 변해 있어서, 해설과 근거가 어긋난 채로 남는다.
 *
 * <h2>🔴 모든 시각이 문자열이다</h2>
 *
 * {@code LocalDateTime} 을 그대로 담으면 직렬화 설정({@code JavaTimeModule}·타임스탬프 형식)에
 * 따라 저장 모양이 달라진다. 스냅샷은 <b>설정이 바뀌어도 같은 글자</b>여야 하므로 ISO 문자열로
 * 굳혀서 담는다. 숫자도 같은 이유로 자리수를 고정한 문자열이다.
 *
 * <h2>🔴 {@code alert.message} 를 담지 않는다 (2026-08-03 관제탑 확정)</h2>
 *
 * 알림 문구는 {@code S15P11E205-241} 에서 전이 기반으로 전면 개편된다. 문구 문자열을 입력으로
 * 쓰면 그때 <b>조용히</b> 깨진다 — 파싱이 실패하는 것이 아니라 모델이 다른 문장을 읽고 다른
 * 해설을 내놓는다. 그래서 {@link AlertFacts} 는 문구가 아니라 <b>등급·방향·측정값·판정 구간</b>
 * 이라는 구조화된 사실만 담는다. 이 넷은 -241 이 바꾸지 않는다.
 *
 * @param schemaVersion  스냅샷 형식 버전. 나중에 모양이 바뀌어도 옛 행을 읽을 수 있게 한다
 * @param alertCount24h  최근 24시간 같은 센서의 알림 횟수. "지속 중인가" 를 판단할 유일한 근거다
 */
public record ReportContext(
        String schemaVersion,
        long tankId,
        long alertId,
        String generatedAt,
        AlertFacts alert,
        List<SpeciesFacts> species,
        List<ReadingFacts> current,
        int alertCount24h
) {

    /** 현재 스냅샷 형식. 모양을 바꾸면 올린다. */
    public static final String SCHEMA_VERSION = "report-v1";

    public ReportContext {
        species = species == null ? List.of() : List.copyOf(species);
        current = current == null ? List.of() : List.copyOf(current);
    }

    /**
     * 알림 하나의 구조화된 사실.
     *
     * @param stage          표시 등급 4단계. {@code severity} 3단계로는 암모니아가 접힌다
     * @param direction      {@code UP}/{@code DOWN}. 방향이 의미 없는 알림은 {@code null}
     * @param value          판정 시점의 측정값. 암모니아·기기 알림은 {@code null} 이다 —
     *                       암모니아 값은 서수(0~3)라 실으면 "평균 2.0" 같은 헛소리가 된다
     * @param normalMin      도감 교집합 하한. 어종이 0마리면 구간 자체가 없어 {@code null}
     * @param elapsedMinutes 발생 후 경과 분. 리포트를 만드는 시점 기준이다
     */
    public record AlertFacts(
            String sensorType,
            String sensorLabel,
            String stage,
            String severity,
            String direction,
            String value,
            String unit,
            String normalMin,
            String normalMax,
            String warnMin,
            String warnMax,
            String triggeredAt,
            long elapsedMinutes
    ) {
    }

    /**
     * 어항에 사는 어종 하나.
     *
     * <p>이게 있어야 모델이 <b>구체적으로</b> 답한다. "수온이 높습니다" 와 "흰동가리는 26 ℃ 를
     * 넘으면 …" 은 같은 입력에서 나오는 다른 품질의 문장이고, 차이를 만드는 것은 어종뿐이다.
     *
     * @param salinityMinPpt 🔴 단위는 ppt 다. 근거는 {@link PromptUnits} 에 있다
     */
    public record SpeciesFacts(
            String commonName,
            String scientificName,
            Integer quantity,
            String tempMin,
            String tempMax,
            String phMin,
            String phMax,
            String salinityMinPpt,
            String salinityMaxPpt
    ) {
    }

    /**
     * 지금 이 순간의 센서값 하나.
     *
     * @param ageSeconds 받은 지 몇 초 지났나. {@code received_at} 기준이다
     * @param stale      임계를 넘게 조용한 값. <b>모델이 이걸 "정상" 으로 읽으면 안 된다</b> —
     *                   기기가 죽어서 옛 값이 남아 있는 것이지 지금 상태가 아니다
     */
    public record ReadingFacts(
            String sensorType,
            String sensorLabel,
            String value,
            String unit,
            long ageSeconds,
            boolean stale
    ) {
    }
}
