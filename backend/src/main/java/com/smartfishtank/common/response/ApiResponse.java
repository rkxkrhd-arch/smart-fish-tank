package com.smartfishtank.common.response;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 공통 API 응답 포맷.
 *
 * <p>성공: {@code {"success": true, "data": ... }}<br>
 * 실패: {@code {"success": false, "error": {"code": ..., "message": ...}}}
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiResponse<T>(
        boolean success,
        T data,
        ErrorBody error
) {

    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(true, data, null);
    }

    public static ApiResponse<Void> ok() {
        return new ApiResponse<>(true, null, null);
    }

    public static ApiResponse<Void> error(String code, String message) {
        return new ApiResponse<>(false, null, new ErrorBody(code, message));
    }

    public record ErrorBody(String code, String message) {
    }
}
