package com.smartfishtank.common.exception;

import lombok.Getter;

/**
 * 비즈니스 규칙 위반 예외. {@link ErrorCode}로 상태·코드·메시지를 전달한다.
 */
@Getter
public class BusinessException extends RuntimeException {

    private final ErrorCode errorCode;

    public BusinessException(ErrorCode errorCode) {
        super(errorCode.getMessage());
        this.errorCode = errorCode;
    }

    public BusinessException(ErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }
}
