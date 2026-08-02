package com.smartfishtank.common.exception;

import com.smartfishtank.common.response.ApiResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * 전역 예외 처리기. 모든 예외를 {@link ApiResponse} 실패 포맷으로 변환한다.
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ApiResponse<Void>> handleBusinessException(BusinessException e) {
        ErrorCode errorCode = e.getErrorCode();
        log.warn("BusinessException: {} - {}", errorCode.getCode(), e.getMessage());
        return ResponseEntity.status(errorCode.getStatus())
                .body(ApiResponse.error(errorCode.getCode(), e.getMessage()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResponse<Void>> handleValidation(MethodArgumentNotValidException e) {
        ErrorCode errorCode = ErrorCode.INVALID_INPUT_VALUE;
        FieldError fieldError = e.getBindingResult().getFieldError();
        String message = fieldError != null
                ? fieldError.getField() + ": " + fieldError.getDefaultMessage()
                : errorCode.getMessage();
        return ResponseEntity.status(errorCode.getStatus())
                .body(ApiResponse.error(errorCode.getCode(), message));
    }

    /**
     * 지원하지 않는 HTTP 메서드 → 405.
     */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiResponse<Void>> handleMethodNotSupported(HttpRequestMethodNotSupportedException e) {
        ErrorCode errorCode = ErrorCode.METHOD_NOT_ALLOWED;
        log.warn("Method not supported: {}", e.getMessage());
        return ResponseEntity.status(errorCode.getStatus())
                .body(ApiResponse.error(errorCode.getCode(), errorCode.getMessage()));
    }

    /**
     * 클라이언트 요청 형식 오류 → 400. 서버 결함이 아니므로 500으로 내보내지 않는다.
     *
     * <ul>
     *   <li>{@code HttpMessageNotReadableException} — 본문 누락, 깨진 JSON, 잘못된 인코딩</li>
     *   <li>{@code ServletRequestBindingException} — 필수 헤더/파라미터 누락</li>
     *   <li>{@code MethodArgumentTypeMismatchException} — 경로변수·파라미터 타입 불일치</li>
     * </ul>
     *
     * <p>상세 원인은 로그에만 남긴다(내부 구조 노출 방지).
     */
    @ExceptionHandler({
            HttpMessageNotReadableException.class,
            ServletRequestBindingException.class,
            MethodArgumentTypeMismatchException.class
    })
    public ResponseEntity<ApiResponse<Void>> handleBadRequest(Exception e) {
        ErrorCode errorCode = ErrorCode.INVALID_INPUT_VALUE;
        log.warn("Bad request - {}: {}", e.getClass().getSimpleName(), e.getMessage());
        return ResponseEntity.status(errorCode.getStatus())
                .body(ApiResponse.error(errorCode.getCode(), errorCode.getMessage()));
    }

    /**
     * 매핑되지 않은 경로 → 404. <b>서버 장애가 아니라 없는 기능이다.</b>
     *
     * <p>이 핸들러가 없으면 아래 {@code Exception.class} 가 삼켜 <b>500</b> 이 나간다
     * (FE 가 운영 서버에서 실제로 확인했다). 그러면 앱이 "서버가 죽었다" 와
     * "아직 안 만든 기능이다" 를 구분할 수 없다.
     *
     * <h2>실제로 던져지는 것은 {@code NoResourceFoundException} 하나다</h2>
     *
     * Spring Boot 3.5.3 / spring-webmvc 6.2.8 기준으로 소스를 대조해 확인했다.
     *
     * <pre>
     * WebMvcProperties#staticPathPattern    기본값 "/**" 로 정적 리소스 핸들러가 등록된다
     * → 핸들러는 <b>항상 찾아진다</b>          그래서 DispatcherServlet#noHandlerFound 는 호출되지 않고
     *                                        NoHandlerFoundException 도 던져지지 않는다
     * ResourceHttpRequestHandler            파일이 없으면 NoResourceFoundException 을 던진다
     * NoResourceFoundException              extends ServletException · getStatusCode() = 404
     * </pre>
     *
     * <p>그런데도 {@code NoHandlerFoundException} 을 함께 잡는다.
     * {@code spring.web.resources.add-mappings=false} 로 정적 매핑을 끄면 그쪽이 던져지는데,
     * 그때 조용히 500 으로 되돌아가기 때문이다. 스프링 자신도 이 둘을 한 배열로 묶어 다룬다
     * ({@code ResponseEntityExceptionHandler}).
     *
     * <p>⚠️ 이것만으로는 절반이다. {@code SecurityConfig.PUBLIC_PATHS} 밖의 경로는
     * 매핑을 찾기 전에 <b>401</b> 이 나가 여기 도달하지 않는다. 새 API 를 만들 때는
     * 경로 등록을 함께 확인해야 한다.
     */
    @ExceptionHandler({NoResourceFoundException.class, NoHandlerFoundException.class})
    public ResponseEntity<ApiResponse<Void>> handleNotFound(Exception e) {
        ErrorCode errorCode = ErrorCode.RESOURCE_NOT_FOUND;
        log.warn("No handler - {}: {}", e.getClass().getSimpleName(), e.getMessage());
        return ResponseEntity.status(errorCode.getStatus())
                .body(ApiResponse.error(errorCode.getCode(), errorCode.getMessage()));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handleException(Exception e) {
        log.error("Unhandled exception", e);
        ErrorCode errorCode = ErrorCode.INTERNAL_SERVER_ERROR;
        return ResponseEntity.status(errorCode.getStatus())
                .body(ApiResponse.error(errorCode.getCode(), errorCode.getMessage()));
    }
}
