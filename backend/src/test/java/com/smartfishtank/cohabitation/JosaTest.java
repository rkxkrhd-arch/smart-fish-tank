package com.smartfishtank.cohabitation;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 조사 선택. 어종 이름이 데이터에서 오기 때문에 문장을 미리 써둘 수 없다.
 * 실제 도감에 있는 이름들로 검증한다.
 */
class JosaTest {

    @Test
    @DisplayName("받침이 없으면 는 / 가")
    void 받침_없음() {
        assertThat(Josa.eunNeun("흰동가리")).isEqualTo("는");
        assertThat(Josa.iGa("흰동가리")).isEqualTo("가");
        assertThat(Josa.eunNeun("크로미스")).isEqualTo("는");
    }

    @Test
    @DisplayName("받침이 있으면 은 / 이")
    void 받침_있음() {
        assertThat(Josa.eunNeun("블루탱")).isEqualTo("은");
        assertThat(Josa.iGa("블루탱")).isEqualTo("이");
        assertThat(Josa.eunNeun("곰치류 곰")).isEqualTo("은");
    }

    @Test
    @DisplayName("괄호로 끝나면 그 앞의 한글 음절을 본다 — 도감에 실제로 있는 형태")
    void 괄호로_끝나는_이름() {
        // "모레이 (곰치)" → 마지막 한글 음절 '치' → 받침 없음
        assertThat(Josa.eunNeun("모레이 (곰치)")).isEqualTo("는");
        // "클라운피시 (일반)" → '반' → 받침 있음
        assertThat(Josa.eunNeun("클라운피시 (일반)")).isEqualTo("은");
    }

    @Test
    @DisplayName("라틴 문자가 섞여도 마지막 한글 음절로 판단한다")
    void 라틴_문자_섞임() {
        // "Genicanthus 속 엔젤피시" → '시' → 받침 없음
        assertThat(Josa.eunNeun("Genicanthus 속 엔젤피시")).isEqualTo("는");
    }

    @Test
    @DisplayName("한글이 없으면 받침 없는 쪽으로 본다")
    void 한글이_없으면() {
        assertThat(Josa.eunNeun("Amphiprion")).isEqualTo("는");
        assertThat(Josa.eunNeun("")).isEqualTo("는");
        assertThat(Josa.eunNeun(null)).isEqualTo("는");
    }

    @Test
    @DisplayName("🔴 와/과 는 은/는 과 방향이 반대다")
    void 와과는_방향이_반대다() {
        // 받침 있음 → 은 · 과
        assertThat(Josa.eunNeun("블루탱")).isEqualTo("은");
        assertThat(Josa.waGwa("블루탱")).isEqualTo("과");

        // 받침 없음 → 는 · 와
        assertThat(Josa.eunNeun("곰치")).isEqualTo("는");
        assertThat(Josa.waGwa("곰치")).isEqualTo("와");
    }

    @Test
    @DisplayName("와/과 — 실제 도감 이름들")
    void 와과_실제이름() {
        assertThat(Josa.waGwa("배슬렛")).isEqualTo("과");         // 받침 ㅅ
        assertThat(Josa.waGwa("소형 청줄돔")).isEqualTo("과");     // 받침 ㅁ
        assertThat(Josa.waGwa("돛양태")).isEqualTo("와");         // 받침 없음
        assertThat(Josa.waGwa("실고기")).isEqualTo("와");
        assertThat(Josa.waGwa("모래 망둑어")).isEqualTo("와");
        assertThat(Josa.waGwa("쏨뱅이")).isEqualTo("와");
    }
}
