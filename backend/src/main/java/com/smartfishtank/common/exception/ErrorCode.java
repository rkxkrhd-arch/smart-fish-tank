package com.smartfishtank.common.exception;

import org.springframework.http.HttpStatus;

/**
 * 애플리케이션 공통 에러 코드.
 * 도메인별 코드는 각 도메인에서 이 규칙(접두어 + 3자리)을 따라 확장한다.
 */
public enum ErrorCode {

    // 공통 (C###)
    INVALID_INPUT_VALUE(HttpStatus.BAD_REQUEST, "C001", "입력값이 올바르지 않습니다."),
    METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "C002", "지원하지 않는 HTTP 메서드입니다."),
    RESOURCE_NOT_FOUND(HttpStatus.NOT_FOUND, "C003", "요청한 리소스를 찾을 수 없습니다."),
    INTERNAL_SERVER_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "C500", "서버 내부 오류가 발생했습니다."),

    // 어종 (S###)
    SPECIES_NOT_FOUND(HttpStatus.NOT_FOUND, "S001", "어종을 찾을 수 없습니다."),

    // 어항 (T###)
    TANK_NOT_FOUND(HttpStatus.NOT_FOUND, "T001", "어항을 찾을 수 없습니다."),
    TANK_FORBIDDEN(HttpStatus.FORBIDDEN, "T002", "해당 어항에 대한 권한이 없습니다."),
    // 어항을 참조하는 테이블이 10개다(device·sensor_reading·alert·tank_livestock 등).
    // 남은 데이터를 대신 지우지 않고 거부한다 — 삭제로 남의 도메인 데이터를 날리지 않기 위해서다.
    TANK_HAS_DEPENDENTS(HttpStatus.CONFLICT, "T003", "어항에 연결된 데이터가 있어 삭제할 수 없습니다."),

    // 사육 생물 (L###)
    LIVESTOCK_NOT_FOUND(HttpStatus.NOT_FOUND, "L001", "사육 생물을 찾을 수 없습니다."),

    // 알림 (A###)
    // ⚠️ S15P11E205-189 가 A001 을 선점했다. 다른 브랜치에서 같은 상수나 같은 코드 문자열을
    //    다시 추가하지 마라 — enum 이라 이름이 겹치면 머지 충돌이 아니라 컴파일 오류가 나고,
    //    코드 문자열만 겹치면 컴파일은 통과하는데 FE 가 두 뜻을 구별할 수 없게 된다.
    ALERT_NOT_FOUND(HttpStatus.NOT_FOUND, "A001", "알림을 찾을 수 없습니다."),

    // 사용자 (U###)
    // ⚠️ S15P11E205-221 에서 선점했다. -184 에서 같은 상수를 다시 추가하지 마라 —
    //    enum 이라 중복되면 머지 충돌이 아니라 컴파일 오류가 난다. (-184 에 공지 완료)
    USER_NOT_FOUND(HttpStatus.NOT_FOUND, "U001", "사용자를 찾을 수 없습니다."),

    // 급여 (F###)
    // ⚠️ S15P11E205-195 가 F001~F003 을 선점했다. 다른 브랜치에서 같은 상수나 같은 코드
    //    문자열을 다시 추가하지 마라 — enum 이라 중복되면 머지 충돌이 아니라 컴파일 오류가 난다.
    ACTUATOR_NOT_FOUND(HttpStatus.NOT_FOUND, "F001", "급여기를 찾을 수 없습니다."),
    FEED_COEFFICIENT_MISSING(HttpStatus.CONFLICT, "F002", "급여량 환산 계수가 설정되지 않았습니다."),
    FEEDING_SCHEDULE_NOT_FOUND(HttpStatus.NOT_FOUND, "F003", "급여 예약을 찾을 수 없습니다.");

    private final HttpStatus status;
    private final String code;
    private final String message;

    ErrorCode(HttpStatus status, String code, String message) {
        this.status = status;
        this.code = code;
        this.message = message;
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getCode() {
        return code;
    }

    public String getMessage() {
        return message;
    }
}
