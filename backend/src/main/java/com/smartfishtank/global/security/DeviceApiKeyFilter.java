package com.smartfishtank.global.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartfishtank.common.exception.ErrorCode;
import com.smartfishtank.common.response.ApiResponse;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

/**
 * 디바이스(Jetson 등) 요청용 API-Key 인증 필터 — FIX-2로 JWT 필터와 물리적으로 분리된 골격.
 *
 * <p>{@code X-Device-Key} 헤더를 설정값과 비교한다.
 * 키가 설정되지 않은(비어 있는) dev 환경에서는 편의상 통과시키고 경고만 남긴다.
 */
@Slf4j
public class DeviceApiKeyFilter extends OncePerRequestFilter {

    public static final String DEVICE_KEY_HEADER = "X-Device-Key";
    private static final String DEVICE_ROLE = "ROLE_DEVICE";

    private final String configuredApiKey;
    private final ObjectMapper objectMapper;

    public DeviceApiKeyFilter(String configuredApiKey, ObjectMapper objectMapper) {
        this.configuredApiKey = configuredApiKey;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        if (!StringUtils.hasText(configuredApiKey)) {
            log.warn("DEVICE_API_KEY 미설정 — 디바이스 요청을 인증 없이 통과시킵니다(dev 전용). prod에서 반드시 주입하세요.");
            authenticateDevice();
            filterChain.doFilter(request, response);
            return;
        }

        String provided = request.getHeader(DEVICE_KEY_HEADER);
        if (configuredApiKey.equals(provided)) {
            authenticateDevice();
            filterChain.doFilter(request, response);
            return;
        }

        log.warn("디바이스 API-Key 불일치 — {} {}", request.getMethod(), request.getRequestURI());
        writeUnauthorized(response);
    }

    private void authenticateDevice() {
        var authentication = new UsernamePasswordAuthenticationToken(
                "device", null, List.of(new SimpleGrantedAuthority(DEVICE_ROLE)));
        SecurityContextHolder.getContext().setAuthentication(authentication);
    }

    private void writeUnauthorized(HttpServletResponse response) throws IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        ApiResponse<Void> body = ApiResponse.error(
                ErrorCode.INVALID_INPUT_VALUE.getCode(), "유효하지 않은 디바이스 키입니다.");
        objectMapper.writeValue(response.getWriter(), body);
    }
}
