package com.smartfishtank.common.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * JDBC 접속 시간대가 UTC 인지 고정한다. <b>이 파일이 막는 것은 설정 한 줄이다</b>(S15P11E205-243).
 *
 * <h2>왜 이런 테스트가 필요한가</h2>
 *
 * 2026-08-03 까지 URL 에 {@code serverTimezone=Asia/Seoul} 이 있었다. MySQL 은
 * {@code default-time-zone='+00:00'} 로 UTC 이고 JVM 도 UTC 인데 드라이버만 서울로 믿었다.
 * 그래서 드라이버가 쓸 때 +9, 읽을 때 −9 를 걸었다.
 *
 * <p><b>왕복이 대칭이라 거의 모든 조회가 맞아 보였다.</b> 통합 테스트도 전부 통과했다 —
 * 넣은 값을 그대로 돌려받으니까. 유일하게 드러난 곳이 {@code alert} 응답인데,
 * 거기서는 컬럼을 UTC 로 전제하고 {@code +09:00} 을 붙여서 9시간 미래가 나갔다.
 *
 * <p>즉 이 버그는 <b>데이터를 왕복시키는 테스트로는 절대 잡히지 않는다.</b>
 * 그래서 값이 아니라 설정 문자열을 직접 본다.
 *
 * <h2>왜 컨테이너를 띄우지 않는가</h2>
 *
 * Testcontainers 는 {@code @ServiceConnection} 으로 {@code spring.datasource.url} 을
 * <b>통째로 덮어쓴다.</b> 그래서 컨테이너를 띄운 테스트는 우리가 쓴 URL 을 아예 지나가지 않고,
 * 이 회귀를 잡을 수 없다. 설정 파일을 직접 읽는 편이 정확하고 빠르다.
 */
class DatasourceTimeZoneTest {

    private static String applicationYml() throws IOException {
        try (InputStream in = Objects.requireNonNull(
                DatasourceTimeZoneTest.class.getResourceAsStream("/application.yml"),
                "application.yml 을 찾을 수 없다")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /** 설정 줄만 뽑는다. 주석에는 사고 경위로 Asia/Seoul 이 적혀 있어 그대로 검사하면 오탐이 난다. */
    private static String datasourceUrlLine() throws IOException {
        return applicationYml().lines()
                .map(String::strip)
                .filter(line -> line.startsWith("url:") && line.contains("jdbc:mysql"))
                .findFirst()
                .orElseThrow(() -> new AssertionError("datasource url 줄을 찾을 수 없다"));
    }

    @Test
    @DisplayName("접속 시간대가 UTC 로 못 박혀 있다")
    void connectionTimeZoneIsUtc() throws IOException {
        assertThat(datasourceUrlLine())
                .as("드라이버에 알려주는 서버 시간대. MySQL 이 UTC 이므로 여기도 UTC 여야 한다")
                .contains("connectionTimeZone=UTC");
    }

    @Test
    @DisplayName("서울 시간대를 다시 넣지 않았다 — 이게 9시간 어긋남의 원인이었다")
    void neverSeoul() throws IOException {
        assertThat(datasourceUrlLine())
                .as("MySQL 은 UTC 다. 서울이라고 알려주면 드라이버가 쓸 때 +9, 읽을 때 -9 를 건다")
                .doesNotContain("Asia/Seoul");
    }

    @Test
    @DisplayName("레거시 별칭 serverTimezone 을 함께 쓰지 않는다 — 어느 쪽이 이길지 모호해진다")
    void noLegacyAlias() throws IOException {
        assertThat(datasourceUrlLine())
                .as("serverTimezone 은 Connector/J 8 에서 connectionTimeZone 의 레거시 별칭이다. "
                        + "둘을 같이 두면 우선순위가 드라이버 버전에 따라 달라진다")
                .doesNotContain("serverTimezone");
    }

    @Test
    @DisplayName("MySQL 설정도 UTC 다 — 둘 중 하나만 바뀌면 다시 어긋난다")
    void mysqlConfigIsUtc() throws IOException {
        // infra/mysql/my.cnf 는 백엔드 모듈 밖이라 클래스패스에 없다.
        // 경로로 읽되, 없으면 조용히 통과시킨다(모듈 단독 빌드를 깨뜨리지 않는다).
        java.nio.file.Path cnf = java.nio.file.Path.of("..", "infra", "mysql", "my.cnf");
        if (!java.nio.file.Files.exists(cnf)) {
            return;
        }
        String text = java.nio.file.Files.readString(cnf, StandardCharsets.UTF_8);
        assertThat(text)
                .as("URL 과 my.cnf 가 짝이다. 한쪽만 바꾸면 드라이버가 다시 시각을 옮긴다")
                .contains("+00:00");
    }
}
