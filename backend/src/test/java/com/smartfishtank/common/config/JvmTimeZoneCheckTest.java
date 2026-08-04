package com.smartfishtank.common.config;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * JVM 타임존 판정.
 *
 * <p>여기서 고정하는 것은 <b>이름이 아니라 오프셋으로 판단한다</b>는 것 하나다.
 * {@code UTC}·{@code Etc/UTC}·{@code Z} 는 이름이 다르지만 같은 뜻이고, 이름으로 비교하면
 * 그중 하나만 통과해 <b>경고가 잘못 울린다.</b> 늑대가 자주 울면 아무도 안 본다.
 */
class JvmTimeZoneCheckTest {

    /** 겨울(서머타임 없음). 유럽 존의 답이 계절에 따라 갈리므로 시점을 고정한다. */
    private static final Instant WINTER = Instant.parse("2026-01-15T00:00:00Z");

    /** 여름(북반구 서머타임 적용 구간). */
    private static final Instant SUMMER = Instant.parse("2026-08-04T00:00:00Z");

    @Test
    @DisplayName("UTC 는 이름이 여러 가지다 — 전부 통과해야 한다")
    void acceptsEverySpellingOfUtc() {
        assertThat(JvmTimeZoneCheck.isUtc(ZoneOffset.UTC, SUMMER)).isTrue();
        assertThat(JvmTimeZoneCheck.isUtc(ZoneId.of("UTC"), SUMMER)).isTrue();
        assertThat(JvmTimeZoneCheck.isUtc(ZoneId.of("Etc/UTC"), SUMMER)).isTrue();
        assertThat(JvmTimeZoneCheck.isUtc(ZoneId.of("Z"), SUMMER)).isTrue();
        assertThat(JvmTimeZoneCheck.isUtc(ZoneId.of("+00:00"), SUMMER)).isTrue();
    }

    @Test
    @DisplayName("🔴 KST 는 걸러야 한다 — 이 티켓에서 실제로 9시간 어긋난 조합이다")
    void rejectsKst() {
        assertThat(JvmTimeZoneCheck.isUtc(ZoneId.of("Asia/Seoul"), SUMMER)).isFalse();
        assertThat(JvmTimeZoneCheck.isUtc(ZoneOffset.ofHours(9), SUMMER)).isFalse();
    }

    @Test
    @DisplayName("서머타임이 있는 존은 시점에 따라 답이 갈린다 — 겨울 런던은 오프셋 0 이라 통과다")
    void dependsOnTheInstantForDstZones() {
        ZoneId london = ZoneId.of("Europe/London");

        assertThat(JvmTimeZoneCheck.isUtc(london, WINTER))
                .as("겨울에는 오프셋이 0 이라 실제로 어긋나지 않는다")
                .isTrue();
        assertThat(JvmTimeZoneCheck.isUtc(london, SUMMER))
                .as("여름에는 +01:00 이라 값이 한 시간 밀린다")
                .isFalse();
    }

    @Test
    @DisplayName("음수 오프셋도 걸러야 한다 — 방향이 아니라 0 인지가 기준이다")
    void rejectsNegativeOffsets() {
        assertThat(JvmTimeZoneCheck.isUtc(ZoneId.of("America/New_York"), SUMMER)).isFalse();
        assertThat(JvmTimeZoneCheck.isUtc(ZoneOffset.ofHours(-5), SUMMER)).isFalse();
    }
}
