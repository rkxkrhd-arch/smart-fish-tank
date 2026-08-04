package com.smartfishtank.ai.llm;

import java.net.http.HttpClient;
import java.time.Duration;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * {@link LlmClient} 등록. <b>켜져 있고 설정이 다 있을 때만</b> 실제 클라이언트다.
 *
 * <h2>🔴 왜 {@code @ConditionalOnProperty} + {@code @ConditionalOnMissingBean} 두 빈이 아닌가</h2>
 *
 * 원래 계획은 {@code GmsLlmClient} 에 {@code @ConditionalOnProperty} 를,
 * {@code DisabledLlmClient} 에 {@code @ConditionalOnMissingBean} 을 붙이는 것이었다.
 * 그 조합은 <b>자동설정(auto-configuration) 안에서만 순서가 보장된다.</b> 애플리케이션
 * 소유의 {@code @Component}·{@code @Configuration} 은 등록 순서가 스캔 순서에 따라
 * 정해지므로, {@code @ConditionalOnMissingBean} 이 <b>먼저 평가되면 둘 다 등록</b>되고
 * 주입 지점에서 {@code NoUniqueBeanDefinitionException} 이 난다.
 *
 * <p>더 나쁜 경우는 그 반대다 — 순서가 우연히 맞아 <b>지금은 동작하는데</b>, 나중에 누가
 * 패키지 하나를 옮기면 조용히 어긋난다. 컴파일러도 테스트도 잡아주지 않는 종류의 결합이다.
 *
 * <p>그래서 <b>빈은 하나</b>고, 어느 구현체를 쓸지는 이 메서드가 결정한다.
 * 조건이 코드로 보이고 순서에 의존하지 않는다.
 *
 * <h2>플래그가 켜져 있어도 키가 없으면 폴백이다</h2>
 *
 * {@code enabled=true} 만 보고 실제 클라이언트를 등록하면, 키가 비어 있는 환경에서
 * <b>조회마다 401 왕복</b>을 한다. 화면에 나가는 문장은 어차피 폴백 문구라 같은데
 * 네트워크만 태우고 로그만 더러워진다({@link LlmProperties#callable()}).
 *
 * <h2>부팅 로그를 한 줄 남긴다</h2>
 *
 * 폴백 클라이언트 자체는 {@code debug} 로 조용하다({@link DisabledLlmClient} javadoc).
 * 그러면 "왜 요약이 고정 문구인가" 를 알 방법이 없어지므로 <b>부팅 때 한 번</b>은 알린다.
 * 조회마다가 아니라 한 번이라 로그가 쌓이지 않는다.
 */
@Slf4j
@Configuration
@EnableConfigurationProperties(LlmProperties.class)
public class LlmClientConfig {

    /**
     * @param builder 스프링이 자동설정으로 주는 {@code RestClient.Builder}.
     *                프로토타입 스코프라 여기서 고쳐 써도 다른 곳에 영향이 없다
     */
    @Bean
    public LlmClient llmClient(LlmProperties properties, RestClient.Builder builder) {
        if (!properties.callable()) {
            log.info("[LLM] 폴백으로 동작한다 — enabled={} base-url={} api-key={} "
                            + "(요약 카드는 고정 문구가 나간다)",
                    properties.enabled(),
                    properties.baseUrl().isBlank() ? "없음" : "설정됨",
                    properties.apiKey().isBlank() ? "없음" : "설정됨");
            return new DisabledLlmClient();
        }

        // 🔴 키를 로그에 남기지 않는다. 남기는 것은 모델명과 타임아웃뿐이다.
        log.info("[LLM] GMS 클라이언트 활성 model={} timeout={}", properties.model(), properties.timeout());
        return new GmsLlmClient(properties, builder.requestFactory(requestFactory(properties.timeout())));
    }

    /**
     * 연결과 읽기에 <b>같은 값</b>을 건다.
     *
     * <p>🔴 <b>타임아웃이 없으면 이 호출은 영원히 매달린다.</b> 기본 {@code RestClient} 는
     * 무한 대기이고, 그러면 요약 요청 하나가 톰캣 워커를 붙잡은 채 남는다. 조회마다 하나씩
     * 쌓이면 <b>그래프 요청까지 대기열에 걸려</b> 화면 전체가 멈춘다 —
     * 엔드포인트를 분리한 이유가 무의미해진다.
     *
     * <p>{@link JdkClientHttpRequestFactory} 를 쓰는 이유는 JDK 21 내장이라 의존성이 늘지 않고,
     * {@code SimpleClientHttpRequestFactory} 의 {@code int} 밀리초 setter 처럼 폐기 예정
     * API 를 건드리지 않기 때문이다.
     */
    private static ClientHttpRequestFactory requestFactory(Duration timeout) {
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(timeout).build());
        factory.setReadTimeout(timeout);
        return factory;
    }
}
