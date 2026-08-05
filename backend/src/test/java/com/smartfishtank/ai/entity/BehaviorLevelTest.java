package com.smartfishtank.ai.entity;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * AI 행동 판정값 해석 규칙 고정({@code S15P11E205-259}).
 *
 * <p>여기서 지키는 핵심은 <b>"모른다" 가 절대 "이상 없음" 으로 접히지 않는다</b>는 것이다.
 * 접히는 순간 판정 경로가 "정상으로 돌아왔습니다" 알림을 잘못 쏜다.
 */
class BehaviorLevelTest {

    @Test
    @DisplayName("계약 3값을 해석한다")
    void 계약_3값() {
        assertThat(BehaviorLevel.parse("LOW")).contains(BehaviorLevel.LOW);
        assertThat(BehaviorLevel.parse("NORMAL")).contains(BehaviorLevel.NORMAL);
        assertThat(BehaviorLevel.parse("HIGH")).contains(BehaviorLevel.HIGH);
    }

    /**
     * 이 값은 <b>다른 팀이 발행</b>한다. 표기가 한 칸 흔들렸다고 경보를 통째로 잃는 쪽이
     * 더 나쁘다. {@code AmmoniaLevel.parse}(우리가 만들어 우리가 읽는 값)보다 느슨한 이유다.
     */
    @Test
    @DisplayName("대소문자와 앞뒤 공백은 봐준다")
    void 표기_흔들림() {
        assertThat(BehaviorLevel.parse("low")).contains(BehaviorLevel.LOW);
        assertThat(BehaviorLevel.parse("  High  ")).contains(BehaviorLevel.HIGH);
    }

    /**
     * 🔴 이 테스트가 깨지면 회복 알림이 잘못 나간다.
     *
     * <p>2026-08-03 이전 161행이 전부 {@code null} 이고, AI 가 값을 늘리면 모르는 문자열이 온다.
     * 둘 다 "AI 가 이상 없다고 말했다" 가 아니라 <b>"우리가 모른다"</b> 다.
     */
    @Test
    @DisplayName("🔴 모르는 값·null·공백은 NORMAL 이 아니라 empty 다")
    void 모르는_값은_판정하지_않는다() {
        assertThat(BehaviorLevel.parse(null)).isEmpty();
        assertThat(BehaviorLevel.parse("")).isEmpty();
        assertThat(BehaviorLevel.parse("   ")).isEmpty();
        assertThat(BehaviorLevel.parse("ERRATIC")).isEmpty();
        // 옛 boolean 계약의 흔적이 흘러들어와도 정상으로 읽지 않는다.
        assertThat(BehaviorLevel.parse("false")).isEmpty();
        assertThat(BehaviorLevel.parse("true")).isEmpty();
    }

    @Test
    @DisplayName("abnormal 은 NORMAL 만 제외한다 — 방향은 direction 축이 따로 든다")
    void 이상_여부() {
        assertThat(BehaviorLevel.LOW.abnormal()).isTrue();
        assertThat(BehaviorLevel.HIGH.abnormal()).isTrue();
        assertThat(BehaviorLevel.NORMAL.abnormal()).isFalse();
    }
}
