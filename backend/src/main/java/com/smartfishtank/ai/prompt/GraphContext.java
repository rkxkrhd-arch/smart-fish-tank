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
 * @param profile       원본 24시간을 훑어 얻은 특징들({@code S15P11E205-274}).
 *                      {@code null} 이면 뽑지 못했고, 그때 해당 줄들이 프롬프트에서 빠진다 —
 *                      근거는 {@link Profile} javadoc
 * @param feeding       최근 24시간 급여 기록. {@code null} 이면 <b>기록이 없다</b>는 뜻이고,
 *                      그때 급여 절을 만들지 않는다. 🔴 "급여하지 않았다" 가 아니다 —
 *                      근거는 {@link Feeding} javadoc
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
        AlertFlow alerts,
        Profile profile,
        Feeding feeding
) {

    /**
     * 스냅샷 규격 버전.
     *
     * <p>{@code v2} 로 올렸다 — {@link Profile}·{@link Feeding} 두 절이 추가되어 <b>모델이 보는
     * 입력의 모양이 달라졌다</b>({@code S15P11E205-274}). 지시문 버전
     * ({@code GraphPromptBuilder.VERSION})과 따로 두는 이유는 둘이 따로 바뀌기 때문이다 —
     * 같은 입력에 문구만 손보는 일과 입력 자체가 늘어나는 일은 다른 사건이다.
     */
    public static final String SCHEMA_VERSION = "graph-v2";

    public GraphContext {
        trend = trend == null ? List.of() : List.copyOf(trend);
        species = species == null ? List.of() : List.copyOf(species);
    }

    /** 이 구간에 등급 변화가 있었나. 지시문이 원인을 물을지 정하는 유일한 기준이다. */
    public boolean hasAlerts() {
        return alerts != null && alerts.total() > 0;
    }

    /**
     * 급여 기록이 <b>실제로</b> 있었나. 지시문이 급여와의 관계를 물을지 정하는 기준이다.
     *
     * <p>{@link #hasAlerts()} 와 같은 규율이다 — 근거가 없으면 묻지 않는다. 급여 기록 없이
     * "급여와의 관계를 설명해라" 하면 모델은 <b>급여 시각을 지어낸다.</b>
     */
    public boolean hasFeeding() {
        return feeding != null && !feeding.events().isEmpty();
    }

    /** 버킷 하나. 시각은 <b>KST</b> 문자열, 값은 자리수를 고정한 문자열이다. */
    public record TrendPoint(String at, String value) {
    }

    /**
     * 원본 24시간을 훑어 얻은 <b>파생 특징</b>들. 값은 전부 <b>이미 계산·서식이 끝난 문자열</b>이다.
     *
     * <h2>🔴 원본을 그대로 싣는 것의 대안이다</h2>
     *
     * 센서는 5초 주기라 24시간이면 지표당 약 17,280행이고, 그것을 프롬프트에 실으면
     * 26만 토큰이 되어 컨텍스트도 타임아웃도 넘긴다. 자세한 근거는
     * {@code RawProfile} javadoc 에 있다. 요지는 <b>읽는 범위는 24시간 전부이고
     * 세는 주체가 SQL 이라는 것</b>이다.
     *
     * <h2>왜 문자열인가 — {@link GraphContext} 전체의 규율이다</h2>
     *
     * 이 record 는 <b>모델에게 준 입력의 스냅샷</b>이지 계산용 자료형이 아니다. 숫자를 담으면
     * 자리수·단위·시간대를 프롬프트 조립부가 다시 정하게 되고, 그러면 "무엇을 보여줬는가" 가
     * 두 곳에 흩어진다. {@code max}·{@code avg} 가 이미 문자열인 것과 같은 판단이다.
     *
     * <h2>{@code null} 은 "그 줄을 만들지 않는다" 는 뜻이다</h2>
     *
     * 🔴 <b>{@code "확인 안 됨"} 으로 채우지 마라.</b> 예를 들어 표준편차는 표본이 1건이면
     * 구조적으로 없는 값인데, 그 자리를 "확인 안 됨" 으로 적으면 모델이 그것을
     * <b>센서 이상 신호</b>로 읽는다({@code appendNormalRange} 가 같은 이유로 줄을 통째로 뺀다).
     *
     * @param maxAt      최고값이 관측된 시각(KST, {@code "08-05 14:32"}).
     *                   🔴 <b>이것이 이 티켓의 핵심 추가다.</b> 지금까지 프롬프트에는 값만 있어
     *                   모델이 {@code "26.4℃까지 올랐다"} 까지만 쓸 수 있었다. 사용자가 그래프에서
     *                   찾는 정보는 <b>그게 언제였나</b> 이고, 그것 없이는 요약이 그래프보다 늘 빈약하다
     * @param minAt      최저값이 관측된 시각(KST)
     * @param spread     표본표준편차. 단위 없는 숫자 문자열이고 단위는 조립부가 붙인다.
     *                   <b>평균이 같아도 출렁인 구간과 평평한 구간을 가른다</b>
     * @param aboveBand  적정 <b>상한</b>을 넘어 있던 시간. {@code "4시간 12분(17.5%)"} 형태다.
     *                   기준이 없으면(암모니아·활동량·어종 미등록) {@code null}
     * @param belowBand  적정 <b>하한</b>에 못 미쳐 있던 시간. 상한과 <b>따로</b> 담는 이유는
     *                   사용자가 할 조치가 정반대이기 때문이다 — 높으면 냉각, 낮으면 히터다
     * @param steepest   가장 급했던 변화. {@code null} 이면 15분 칸이 하나뿐이라 비교할 이웃이 없다
     * @param gaps       수신이 끊겼던 구간들({@code "03:05~04:50"}). 🔴 이게 있으면 통계의
     *                   분모가 24시간이 아니라는 뜻이고, 모델이 그 사실을 문장에 밝힐 수 있다
     * @param stateDwell 상태별 체류 시간({@code "주의 1시간 20분"}). 등급이 있는 지표만 채운다 —
     *                   암모니아는 등급, 활동량은 행동 판정이다. 근거는 {@code StateDwell} javadoc
     * @param escapes    정상을 벗어난 시각들({@code "04:12"}). 등급형 전용이다.
     *                   횟수는 {@link GraphContext#abnormalCount} 가 이미 말하고, 이쪽은 <b>언제</b>다
     * @param dayNight   야간·주간 평균 대비({@code "야간(00~06시) 평균 21 · 주간 평균 58"}).
     *                   <b>활동량만</b> 채운다 — 어류의 휴식 패턴이 활동량 해석의 핵심이고,
     *                   수온·pH 에는 그런 생물학적 기준이 없어 넣으면 모델이 없는 의미를 부여한다
     */
    public record Profile(
            String maxAt,
            String minAt,
            String spread,
            String aboveBand,
            String belowBand,
            Swing steepest,
            List<String> gaps,
            List<String> stateDwell,
            List<String> escapes,
            String dayNight
    ) {

        public Profile {
            gaps = gaps == null ? List.of() : List.copyOf(gaps);
            stateDwell = stateDwell == null ? List.of() : List.copyOf(stateDwell);
            escapes = escapes == null ? List.of() : List.copyOf(escapes);
        }

        /** 실을 것이 하나라도 있나. 전부 비었으면 조립부가 분석 줄을 아예 만들지 않는다. */
        public boolean isEmpty() {
            return maxAt == null && minAt == null && spread == null
                    && aboveBand == null && belowBand == null && steepest == null
                    && gaps.isEmpty() && stateDwell.isEmpty() && escapes.isEmpty()
                    && dayNight == null;
        }

        /**
         * 가장 급했던 15분 변화 하나.
         *
         * <h2>🔴 왜 1시간 추이로는 안 보이는가</h2>
         *
         * 프롬프트의 추이는 1시간 24칸이라 <b>급변이 평균에 묻힌다.</b> 13:40~14:10 에
         * 0.9℃ 올랐다 내려온 사건은 13시·14시 평균에서 거의 사라진다. 사용자가 그래프에서
         * 눈으로 잡아내는 것이 정확히 그 모양이라, 요약이 이것을 놓치면
         * <b>"그래프와 다른 말을 한다"</b> 가 된다.
         *
         * @param at    변화가 일어난 구간({@code "13:45~14:00"}). 시각만 적는다 —
         *              같은 24시간 안이라 날짜가 정보를 주지 않는다
         * @param delta <b>부호가 붙은</b> 변화량({@code "+0.91"}). 🔴 부호를 빼면 모델이
         *              방향을 추측하고, 오른 것과 내린 것은 사용자가 할 조치가 정반대다
         */
        public record Swing(String at, String delta) {
        }
    }

    /**
     * 최근 24시간 <b>급여 기록</b> ({@code S15P11E205-274}).
     *
     * <h2>이게 왜 요약을 풍부하게 하는가</h2>
     *
     * 급여는 <b>어항에서 사람이 일으키는 거의 유일한 사건</b>이다. 값의 움직임에 설명 가능한
     * 원인이 생기는 자리가 여기다.
     *
     * <pre>
     * 활동량   급여 전후로 활동이 오르는 것이 정상이다. 안 오르면 그것이 신호다
     * 암모니아 사료 과다는 암모니아 상승의 대표적 원인이다
     * </pre>
     *
     * <p>🔴 <b>수온·pH 에는 싣지 않는다</b>(2026-08-05 사용자 결정). 급여와 수온 사이에
     * 인과가 없는데 절을 실으면 모델이 <b>억지 인과를 만든다</b> — 프롬프트에 있는 것은
     * 관련 있는 것이라고 읽기 때문이다.
     *
     * <h2>🔴 {@code events} 가 비면 이 객체를 만들지 않는다</h2>
     *
     * {@code -271} 배포 이전의 급여는 <b>어디에도 기록되지 않았다</b>(푸시로 나가고 사라졌다).
     * 그래서 "기록이 0건" 과 "급여하지 않았다" 는 구별할 수 없다. 예약 시각만 실으면
     * 모델이 <b>"예약된 시각에 급여가 확인되지 않았습니다"</b> 라고 쓰는데, 그것은
     * 거짓일 수 있고 사용자를 기기 점검으로 보낸다.
     *
     * <p>{@code AlertFlow} 를 비었을 때 {@code null} 로 두는 것과 같은 규율이다 —
     * 근거가 없으면 절을 만들지 않는다.
     *
     * @param events   실제 급여 기록. <b>오래된 순</b>이다 — 시간 순서로 읽혀야 흐름이 된다
     * @param schedule 저장된 예약 시각들({@code "09:30"}). events 가 있을 때만 <b>보조 정보</b>로
     *                 나간다. 이것만으로는 절을 만들지 않는다
     * @param autoOn   자동 급여가 켜져 있나. {@code null} 이면 확인하지 못했다.
     *                 <b>꺼져 있는데 예약 시각을 보여주면</b> 모델이 그 시각에 급여가 있었다고
     *                 읽으므로 이 값이 필요하다
     */
    public record Feeding(List<Event> events, List<String> schedule, Boolean autoOn) {

        public Feeding {
            events = events == null ? List.of() : List.copyOf(events);
            schedule = schedule == null ? List.of() : List.copyOf(schedule);
        }

        /**
         * 급여 한 건.
         *
         * <p>🔴 <b>급여량(g)이 없다.</b> {@code alert} 에 그 컬럼이 없다 — 문구에 시각만
         * 들어 있다({@code AlertMessageFactory.fed}). 예약 급여량은
         * {@code feeding_schedule.amount_g} 에 있지만 <b>그 예약이 실제로 실행된 건인지</b>
         * 연결할 키가 없어서(예약 결과의 {@code commandId} 는 기기가 만든다) 실으면
         * 실행되지 않은 급여량을 사실처럼 적게 된다.
         *
         * <p>{@code message} 를 담지 않는 것은 {@code AlertNote} 와 같은 이유다 —
         * 알림 문구는 개편 대상이고, 문구를 입력으로 쓰면 그때 <b>조용히</b> 깨진다.
         *
         * @param at      급여 시각(KST). <b>백엔드 수신 시각</b>이다 — 기기 시계는 약 9시간
         *                어긋나 있어 쓰지 않는다({@code FeederInboundService} 의 판단)
         * @param success 성공했나. {@code Stage.NORMAL} 이 완료, {@code CAUTION} 이 실패다.
         *                🔴 실패를 성공으로 뭉치면 모델이 <b>주지 않은 사료를 줬다고</b> 설명한다
         */
        public record Event(String at, boolean success) {
        }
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
