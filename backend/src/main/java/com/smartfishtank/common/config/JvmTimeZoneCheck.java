package com.smartfishtank.common.config;

import jakarta.annotation.PostConstruct;
import java.time.Instant;
import java.time.ZoneId;
import java.util.TimeZone;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 기동할 때 <b>JVM 기본 타임존이 UTC 인지</b> 한 줄로 알린다. {@code S15P11E205-251}.
 *
 * <h2>🔴 왜 필요한가 — 어긋나도 예외가 나지 않는다</h2>
 *
 * 이 저장소는 <b>모든 시각을 UTC 로 다룬다</b>고 전제하고 쓰여 있다
 * ({@code application.yml} 의 {@code connectionTimeZone=UTC} 주석 참조). 그런데 그 전제가
 * 깨져도 <b>부팅은 성공하고 예외도 없다.</b> 값만 9시간 어긋난다.
 *
 * <p>2026-08-04 실측으로 확인한 두 경로다.
 *
 * <pre>
 * SensorGraphRepository.BUCKET_MAPPER
 *     rs.getTimestamp("bucket_start").toLocalDateTime()   ← JVM 기본 타임존으로 변환된다
 * SensorGraphRepository.findLastReceivedAt
 *     queryForObject(..., LocalDateTime.class)            ← 변환되지 않는다(UTC 그대로)
 * </pre>
 *
 * 같은 테이블의 같은 컬럼인데 <b>읽는 방식에 따라 갈린다.</b> JVM 이 UTC 면 둘이 일치하지만
 * KST 면 앞의 것만 +9시간 밀린다. 그 결과 그래프 AI 요약 프롬프트에 <b>오후 2시가 밤 11시로</b>
 * 실렸다 — 파싱도 깨지지 않고 500 도 나지 않고 <b>그럴듯하게 틀렸다.</b>
 *
 * <p>Hibernate 도 같은 축이다. {@code LocalDateTime} 을 JVM 존 기준으로 바인딩하므로
 * 쓸 때와 읽을 때가 서로 상쇄돼 <b>대부분은 정상처럼 보인다.</b> 그러나 같은 컬럼을
 * {@code JdbcTemplate} 으로 읽는 코드({@code AlertQueryRepository})와는 어긋난다.
 *
 * <h2>왜 부팅을 막지 않는가</h2>
 *
 * 개발자 로컬에서 타임존이 KST 인 것은 흔하고, 그 상태로도 <b>대부분의 화면은 동작한다.</b>
 * 부팅을 막으면 로컬 개발이 통째로 멈춘다. {@code fcm.enabled} 기본값이 {@code false} 인 것과
 * 같은 판단이다 — 환경 문제로 앱을 죽이지 않는다.
 *
 * <p>대신 <b>조용한 실패를 시끄럽게</b> 만든다. 이 경고 한 줄이 없으면 "왜 로컬에서만 시각이
 * 다르지" 를 추적하는 데 반나절이 든다(실제로 그렇게 썼다).
 *
 * <h2>배포 서버는 UTC 다</h2>
 *
 * 그래서 운영에서는 이 경고가 나오지 않는다. 나온다면 배포 환경이 바뀐 것이고,
 * <b>그때는 알림 시각·그래프 축·AI 요약이 동시에 어긋난다.</b>
 */
@Slf4j
@Component
public class JvmTimeZoneCheck {

    @PostConstruct
    void report() {
        ZoneId zone = TimeZone.getDefault().toZoneId();

        if (isUtc(zone, Instant.now())) {
            log.info("[시각] JVM 기본 타임존 {} — UTC 오프셋 0. 전 계층이 같은 축을 쓴다", zone);
            return;
        }

        log.warn("""
                🔴 [시각] JVM 기본 타임존이 UTC 가 아니다 (zone={} offset={}).
                   이 상태에서는 같은 컬럼이 읽는 방식에 따라 다른 시각으로 나온다 —
                   SensorGraphRepository 의 버킷 시각은 이 오프셋만큼 밀리고,
                   그래프 AI 요약 프롬프트·차트 x축이 함께 어긋난다. 예외는 나지 않는다.
                   운영은 UTC 여야 한다. 로컬에서 시각을 검증할 때는 TZ=UTC 로 실행할 것.""",
                zone, zone.getRules().getOffset(Instant.now()));
    }

    /**
     * 이 순간의 오프셋이 0 인가.
     *
     * <p><b>존 이름으로 비교하지 않는다.</b> {@code UTC}·{@code Etc/UTC}·{@code Z}·{@code +00:00}
     * 이 모두 같은 뜻인데 문자열은 다르다. 반대로 {@code Europe/London} 은 이름이 UTC 와
     * 무관해 보이지만 겨울에는 오프셋이 0 이다 — 그때는 실제로 문제가 없으므로 통과시키는 것이 맞다.
     *
     * @param at 판단 기준 시각. 서머타임이 있는 존은 <b>시점에 따라 답이 달라지므로</b>
     *           인자로 받는다(테스트가 시계를 고정할 수 있게 하는 목적도 같다)
     */
    static boolean isUtc(ZoneId zone, Instant at) {
        return zone.getRules().getOffset(at).getTotalSeconds() == 0;
    }
}
