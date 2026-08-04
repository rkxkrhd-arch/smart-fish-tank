package com.smartfishtank.ai.prompt;

import java.util.LinkedHashMap;
import java.util.List;

/**
 * 그래프 구간 요약을 만들 때 모델에게 준 <b>입력 스냅샷</b>.
 *
 * <h2>알림 리포트와 성격이 다르다</h2>
 *
 * <pre>
 * ReportContext   사건 하나를 설명한다. alert 에 묶여 영구 보존된다(ai_report)
 * GraphContext    구간을 요약한다. 시간이 지나면 무의미해져 남기지 않는다
 * </pre>
 *
 * 그래서 이 스냅샷은 <b>DB 에 남지 않는다.</b> {@code ai_report} 에 억지로 넣으면
 * {@code alert_id NOT NULL} + {@code uq_report_alert} 와 맞지 않아 스키마를 고쳐야 하고,
 * 그건 다른 브랜치와 충돌한다.
 *
 * <p>⚠️ 캐시도 없다(2026-08-04 관제탑 결정). 조회마다 새로 만든다 — 캐시 키·만료·쿨다운을
 * 두는 복잡도보다 <b>항상 방금 만든 문장</b>이라는 단순함이 낫다고 판단했다. 대신
 * {@code sampleCount == 0} 분기는 남는다. 그건 캐시가 아니라 "할 말이 없으면 부르지 않는다" 다.
 *
 * <h2>🔴 모든 시각 문자열은 한국 시각이다</h2>
 *
 * 그래프 계층의 시각은 전부 <b>UTC 나체</b>({@code LocalDateTime}, 오프셋 없음)인데,
 * 그것을 그대로 실으면 모델이 <b>9시간 어긋난 문장</b>을 쓴다 — "새벽 5시경 최고치" 가
 * 사용자에게는 오후 2시다. 파싱이 깨지지도 500 이 나지도 않고 <b>그럴듯하게 틀린다.</b>
 * 그래서 {@code GraphAiContextFactory} 가 KST 로 옮겨 담고, 이 record 는 그 사실을
 * 계약으로 못 박는다.
 *
 * @param sampleCount   창 안에 실제로 들어온 원본 행 수.
 *                      <b>0 이면 모델을 부르지 않는다</b> — 할 말이 없는데 크레딧만 태운다.
 *                      활동량이 지금 그 경우이고, {@code vision_result} 에 행이 들어오면
 *                      같은 코드가 저절로 실제 요약으로 바뀐다 ({@link NoDataMessages} 참고)
 * @param trend         화면에 그려지는 구간의 버킷들. 이게 있어야 요약이 "지금 화면" 과 맞는다.
 *                      요약 통계(24시간)만으로는 시간/일 토글을 바꿔도 같은 문장이 나온다
 * @param worstLevel    등급형(암모니아) 전용. 연속형은 {@code null}
 * @param abnormalCount 🔴 데이터가 없을 때 {@code 0} 이 아니라 {@code null} 이다.
 *                      "측정을 못 했다" 와 "한 번도 안 벗어났다" 는 정반대 뜻인데,
 *                      0 으로 주면 모델이 <b>센서가 죽은 어항을 안전하다고</b> 설명한다
 * @param lastReceivedAt 이 지표의 마지막 수신 시각(KST). 창 밖까지 포함한다.
 *                      🔴 <b>이게 있어야 모델이 낡은 값을 현재로 읽지 않는다.</b>
 *                      2026-08-03 22:07 KST 부터 브로커가 죽어 새 값이 안 들어오는데,
 *                      그 사실을 안 주면 모델은 24시간 통계를 <b>지금 상태</b>로 설명한다
 *                      ({@code ReportContext.ReadingFacts#stale} 과 같은 판단)
 * @param normalMin     이 지표의 <b>도감 교집합</b> 하한. 어종이 없거나 도감에 범위가 없으면 {@code null}.
 *                      여유폭(±주의폭)을 <b>더하지 않은</b> 값이다 — 그건 알림 판정용 구간이고
 *                      ({@code SpeciesThresholdResolver}) 여기서 필요한 것은 "적정 범위" 다
 * @param species       이름·수량·성향·사육 메모만. <b>도감 범위를 종마다 싣지 않는다</b> —
 *                      근거는 {@link SpeciesNote} javadoc
 * @param alerts        이 창 안에 있었던 등급 변화의 <b>흐름</b>. {@code null} 이면 알림이 없었고,
 *                      그때 지시문은 원인을 아예 묻지 않는다 — 근거는 {@link AlertFlow} javadoc
 */
public record GraphContext(
        String schemaVersion,
        long tankId,
        String metric,
        String metricLabel,
        String interval,
        String from,
        String to,
        long sampleCount,
        String max,
        String avg,
        String min,
        String unit,
        String worstLevel,
        Integer abnormalCount,
        String lastReceivedAt,
        String normalMin,
        String normalMax,
        List<TrendPoint> trend,
        List<SpeciesNote> species,
        AlertFlow alerts
) {

    public static final String SCHEMA_VERSION = "graph-v1";

    public GraphContext {
        trend = trend == null ? List.of() : List.copyOf(trend);
        species = species == null ? List.of() : List.copyOf(species);
    }

    /** 이 구간에 등급 변화가 있었나. 지시문이 원인을 물을지 정하는 유일한 기준이다. */
    public boolean hasAlerts() {
        return alerts != null && alerts.total() > 0;
    }

    /** 버킷 하나. 시각은 <b>KST</b> 문자열, 값은 자리수를 고정한 문자열이다. */
    public record TrendPoint(String at, String value) {
    }

    /**
     * 어항에 사는 생물 하나. <b>도감 범위가 없다.</b>
     *
     * <h2>🔴 왜 범위를 종마다 싣지 않는가 (2026-08-04 실측)</h2>
     *
     * {@code marine_species} 44종의 환경 범위가 <b>전부 동일하다.</b>
     *
     * <pre>
     * 전 종 동일   temp 24.00~26.00 · pH 7.90~8.30 · salinity 26.60~33.20 ppt
     * 종별로 다른 것   aggression · care_note   이 둘뿐이다
     * </pre>
     *
     * 3종을 넣으면 <b>글자까지 똑같은 줄이 3개</b> 나온다. 토큰만 태우는 데 그치지 않고,
     * 모델이 그것을 <b>종별 사실</b>로 읽어 "이 종은 24~26도가 적합합니다" 같은 말을 한다 —
     * 실제로는 그 어항의 모든 종에 해당하는 값이라 종을 특정한 문장이 거짓이 된다.
     *
     * <p>그렇다고 범위를 통째로 빼면 모델이 판단 기준을 <b>자기 사전지식에서 지어낸다.</b>
     * 그래서 범위는 {@link GraphContext#normalMin}·{@link GraphContext#normalMax} 로
     * <b>교집합 한 줄</b>만 남기고, 종별로는 실제로 다른 것만 싣는다.
     *
     * @param aggression {@code PEACEFUL} 18 · {@code SEMI_AGGRESSIVE} 8 · {@code AGGRESSIVE} 10.
     *                   유일하게 종별로 갈리는 구조화된 값이다
     * @param careNote   도감의 사육 메모. <b>사육팁의 근거</b>다 — 이게 없으면 모델이
     *                   일반론(환수·수질 관리)만 반복한다
     */
    public record SpeciesNote(String commonName, Integer quantity, String aggression, String careNote) {
    }

    /**
     * 이 창의 등급 변화 <b>흐름</b>. 전이 목록을 그대로 싣지 않고 접어서 싣는다.
     *
     * <h2>🔴 왜 목록이 아니라 집계인가</h2>
     *
     * {@code alert} 한 행은 등급이 바뀐 사건 하나이고 판정은 5초마다 돈다. 값이 임계 경계
     * 위에서 떨면 <b>24시간에 수십 건</b>이 쌓일 수 있다(흰동가리 수온 상한 26.0 · 여유폭 ±1.0).
     * 그걸 전부 프롬프트에 실으면 <b>토큰의 대부분이 알림 목록</b>이 되고, 200자 요약에는
     * 앞의 몇 건만 반영된다.
     *
     * <p>그렇다고 최신 N건만 남기면 <b>"언제 나빠지기 시작했나" 가 버려진다.</b> 흐름을
     * 설명하려면 그게 가장 필요한 정보다.
     *
     * <p>그래서 전이는 전부 읽고 여기서 접는다. <b>줄 수가 고정</b>이라 3건이든 50건이든
     * 프롬프트 길이가 변하지 않는다.
     *
     * <pre>
     * total 3 이하   그 몇 건을 그대로 보여준다 (접을 것이 없다)
     * total 4 이상   횟수 + 첫 전이 + 최근 3건
     * </pre>
     *
     * <p>⚠️ 실제 하루 전이 건수는 아직 모른다 — {@code alert} 의 현재 내용이 전부 팀의
     * 파이프라인 테스트분이라 볼륨 근거로 쓸 수 없다. 이 구조를 택한 이유가 그것이다.
     * <b>몇 건이든 맞는 쪽</b>을 골랐다.
     *
     * @param total       이 창의 전이 총 횟수
     * @param stageCounts 등급별 횟수. 표시 순서가 의미를 가지므로 <b>순서를 보존하는 맵</b>이어야 한다
     *                    (위험 → 경고 → 주의 → 정상 복귀). 0인 등급은 담지 않는다
     * @param first       가장 오래된 전이. {@code total} 이 3 이하면 {@code null} —
     *                    {@link #recent} 에 이미 들어 있어 같은 줄을 두 번 보여줄 이유가 없다
     * @param recent      최근 전이들(<b>오래된 순</b>). 최대 3건
     * @param truncated   조회 상한({@code Top200})에 닿았나. 🔴 <b>조용히 자르지 않는다</b> —
     *                    참이면 프롬프트가 "이상" 이라고 표시해 모델이 횟수를 단정하지 않게 한다
     */
    public record AlertFlow(
            int total,
            LinkedHashMap<String, Integer> stageCounts,
            AlertNote first,
            List<AlertNote> recent,
            boolean truncated
    ) {

        public AlertFlow {
            // 방어 복사. 선언 타입이 LinkedHashMap 인 것은 의도다 — 표시 순서가 계약이라
            // Map 으로 받으면 호출부가 HashMap 을 넘겨 순서가 조용히 흐트러진다.
            stageCounts = stageCounts == null
                    ? new LinkedHashMap<>() : new LinkedHashMap<>(stageCounts);
            recent = recent == null ? List.of() : List.copyOf(recent);
        }
    }

    /**
     * 전이 하나.
     *
     * <h2>🔴 흐름이 비어 있으면 원인을 묻지 않는다 (2026-08-04 관제탑 결정)</h2>
     *
     * {@link GraphPromptBuilder} javadoc 이 경고한 그대로다 —
     * <i>"원인·전망을 물으면 모델은 아무 일도 없는 구간에서 없는 이상을 만들어낸다."</i>
     *
     * <p>대부분의 구간은 알림이 없다. 근거 없이 원인을 물으면 그럴듯한 거짓이 나오고,
     * 그것은 <b>파싱도 통과하고 화면에도 잘 그려진다.</b> 알림이 있을 때만 물어야 근거가 생긴다.
     *
     * <pre>
     * alerts 비었음   상태 · 추이 · 사육팁
     * alerts 있음     상태 · 이유(이 목록이 근거) · 추이 · 사육팁
     * </pre>
     *
     * <h2>{@code message} 를 담지 않는다</h2>
     *
     * {@code ReportContext} 와 같은 이유다 — 알림 문구는 {@code S15P11E205-241} 에서 전면
     * 개편되고, 문구를 입력으로 쓰면 그때 <b>조용히</b> 깨진다(파싱이 실패하는 것이 아니라
     * 모델이 다른 문장을 읽고 다른 해설을 낸다). 그래서 구조화된 사실만 담는다.
     *
     * @param stage     한국어 표시 등급({@code "주의"}·{@code "경고"}·{@code "위험"}).
     *                  {@code Stage.toAlertStage().label()} 의 값이다 —
     *                  모델에게 영문 enum 을 보내지 않는다
     * @param direction {@code "상한 초과"}·{@code "하한 미달"}. 방향이 없는 알림은 {@code null}
     * @param value     판정 시점의 측정값. 암모니아·기기 알림은 {@code null} 이다 —
     *                  암모니아 값은 서수(0~3)라 실으면 "평균 2.0" 같은 헛소리가 된다
     * @param at        발생 시각(KST)
     */
    public record AlertNote(String stage, String direction, String value, String at) {
    }
}
