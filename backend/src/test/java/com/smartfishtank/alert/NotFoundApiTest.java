package com.smartfishtank.alert;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 없는 경로는 500 이 아니라 404 다 (S15P11E205-189 덩어리 C).
 *
 * <h2>왜 500 이었나</h2>
 *
 * {@code GlobalExceptionHandler} 의 {@code @ExceptionHandler(Exception.class)} 가
 * 스프링이 던지는 <b>매핑 없음</b> 예외까지 삼켰다. FE 가 운영 서버에서 실제로 확인했다.
 * 그러면 앱이 "서버가 죽었다" 와 "아직 안 만든 기능이다" 를 구분할 수 없다.
 *
 * <p>Spring Boot 3.5.3 / spring-webmvc 6.2.8 에서 실제로 던져지는 것은
 * {@code NoResourceFoundException} 이다 — 정적 리소스 핸들러가 {@code "/**"} 에 등록되어
 * <b>핸들러가 항상 찾아지기</b> 때문에 {@code NoHandlerFoundException} 은 나오지 않는다.
 * 이 테스트는 그 사실을 <b>실제 디스패치로</b> 확인한다. 소스만 읽어서는 확신할 수 없는 부분이다.
 *
 * <p>바탕을 {@link AlertQueryTestSupport} 와 공유하는 이유는 컨텍스트와 컨테이너를
 * 그대로 재사용하기 위해서다. MySQL 을 한 번 더 띄우지 않는다.
 */
class NotFoundApiTest extends AlertQueryTestSupport {

    /**
     * {@code /api/v1/tanks/**} 는 {@code PUBLIC_PATHS} 라 인증을 통과한 뒤 매핑을 찾는다.
     * 그래서 <b>401 이 아니라</b> 매핑 없음 경로를 실제로 탄다 — FE 가 500 을 본 상황과 같다.
     */
    @Test
    @DisplayName("🔴 매핑 없는 경로는 404 다 — 예전에는 500 이 나가 서버 장애와 구분되지 않았다")
    void unmappedPathReturns404() throws Exception {
        mockMvc.perform(get("/api/v1/tanks/1/definitely-not-a-real-endpoint"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.error.code").value("C003"));
    }

    @Test
    @DisplayName("알림 경로 아래의 오타도 404 다")
    void unmappedAlertPathReturns404() throws Exception {
        mockMvc.perform(get("/api/v1/alerts/1/not-read"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("C003"));
    }

    /**
     * ⚠️ 이 수정만으로는 절반이다. {@code PUBLIC_PATHS} <b>밖</b>의 경로는 매핑을 찾기 전에
     * 401 이 나가 404 가 되지 않는다. 그것이 잘못된 동작은 아니다 —
     * 인증이 먼저인 것은 의도된 순서다. 여기 적어 두는 이유는 나중에
     * "왜 어떤 오타는 404 인데 어떤 오타는 401 이냐" 는 질문이 반드시 나오기 때문이다.
     */
    @Test
    @DisplayName("PUBLIC_PATHS 밖의 오타는 404 가 아니라 401 이다 — 인증이 먼저다")
    void unmappedPathOutsidePublicPathsStaysUnauthorized() throws Exception {
        mockMvc.perform(get("/api/v1/definitely-not-public/typo"))
                .andExpect(status().isUnauthorized());
    }
}
