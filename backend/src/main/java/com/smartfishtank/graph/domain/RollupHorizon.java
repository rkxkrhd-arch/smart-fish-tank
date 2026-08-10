package com.smartfishtank.graph.domain;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

/**
 * <b>어디까지를 롤업에서 읽고 어디부터를 원본에서 읽을지</b>를 정하는 한 줄짜리 규칙.
 *
 * <p>{@link com.smartfishtank.graph.repository.SensorGraphRepository} 의 주석은
 * "완전히 닫힌 버킷은 롤업, 진행 중인 버킷과 잘린 양 끝은 원본" 이라고만 말한다.
 * 그런데 <b>"닫혔다" 와 "롤업에 들어갔다" 는 같은 시각이 아니다.</b> 그 간격이 이 클래스다.
 *
 * <h2>왜 직전 정시가 아니라 그보다 한 시간 더 앞인가</h2>
 *
 * 롤업 배치는 {@code SensorRollupScheduler} 의 {@code cron = "0 5 * * * *"} 로 <b>매시 5분</b>에 돈다.
 * 그래서 10:00~10:05 사이에는 09:00 버킷이 <b>닫혀 있지만 롤업 테이블에는 아직 없다.</b>
 * 그 구간을 롤업에서 읽으면 조회 결과에 구멍이 뚫린다 — 원본에는 데이터가 멀쩡히 있는데
 * 화면에서만 한 시간이 통째로 사라지고, 5분 뒤에 저절로 나타난다.
 * <b>재현이 어려워 원인을 찾기 가장 나쁜 종류의 버그다.</b>
 *
 * <p><b>분을 보고 판단하지 않는 이유</b> — "10:05 이후면 09:00 버킷도 롤업에 있다" 는 참이지만,
 * 그렇게 만들면 같은 코드가 <b>시각에 따라 다른 소스를 읽는다.</b> 테스트가 실행 시각에 따라
 * 갈리고, 배치가 한 번 실패하면(스케줄러가 예외를 삼키고 로그만 남긴다) 그 가정이 조용히 깨진다.
 * 한 시간을 통째로 원본에 맡기면 <b>배치가 늦든 실패하든 결과가 같다.</b>
 *
 * <p><b>비용은 무시할 수 있다.</b> 이 규칙에서 원본이 맡는 구간은 <b>최대 2시간</b>이다
 * (진행 중인 버킷 + 직전 한 시간). 5초 주기라도 1,440행이고, 24시간 요약에서 롤업이 맡는
 * 나머지 22시간이 17,000행을 대신 흡수한다.
 *
 * <p><b>정확성이 손해 보지 않는다</b>는 점도 중요하다. 롤업은 원본에서 파생된 값이므로
 * 원본을 더 읽어서 틀려지는 경우가 없다. 이 경계를 앞뒤로 옮기는 것은 순수하게
 * <b>비용과 신선도의 거래</b>지 정답과 오답의 문제가 아니다.
 *
 * @param rollupEnd 롤업에서 읽어도 되는 구간의 <b>배타 상한</b>. 항상 정시로 정렬돼 있다.
 */
public record RollupHorizon(LocalDateTime rollupEnd) {

    /**
     * 롤업 배치가 늦어도 안전하도록 비워 두는 시간.
     *
     * <p>1보다 줄이지 마라. 배치가 매시 5분에 돌기 때문에 0 으로 두면 정시 직후 5분 동안
     * 직전 한 시간이 그래프에서 사라진다. 늘리는 것은 안전하지만(원본이 더 많이 맡을 뿐)
     * 원본 스캔이 그만큼 길어진다.
     */
    private static final long BATCH_LAG_HOURS = 1;

    /**
     * 기준 시각으로 지평을 만든다.
     *
     * @param now 기준 시각(UTC). 호출부가 주입한다 — {@code SensorRollupService} 와 같은 이유로
     *            여기서 시계를 읽지 않아야 시계를 목킹하지 않고 단위 테스트할 수 있다.
     */
    public static RollupHorizon at(LocalDateTime now) {
        return new RollupHorizon(
                now.truncatedTo(ChronoUnit.HOURS).minusHours(BATCH_LAG_HOURS));
    }

    /**
     * 이 창에 롤업에서 읽을 구간이 있는가.
     *
     * <p>없으면 롤업 쿼리를 <b>아예 보내지 않는다.</b> 최근 두 시간만 보는 창이 실제로 그렇고,
     * 빈 구간을 쿼리로 보내면 왕복만 늘고 얻는 것이 없다.
     *
     * @param windowFrom 창의 포함 하한
     */
    public boolean hasRollupPortion(LocalDateTime windowFrom) {
        return windowFrom.isBefore(rollupEnd);
    }

    /**
     * 이 창에서 롤업이 맡는 구간의 배타 상한.
     *
     * <p>지평과 창의 상한 중 <b>이른 쪽</b>이다. 과거 페이지를 볼 때 지평을 그대로 쓰면
     * 창 밖의 미래까지 긁어 와 그 페이지에 없어야 할 칸이 섞인다.
     *
     * @param windowToExclusive 창의 배타 상한
     */
    public LocalDateTime rollupEndWithin(LocalDateTime windowToExclusive) {
        return windowToExclusive.isBefore(rollupEnd) ? windowToExclusive : rollupEnd;
    }
}
