package com.smartfishtank.alert.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.smartfishtank.alert.domain.AlertDirection;
import com.smartfishtank.alert.domain.Stage;
import com.smartfishtank.notification.entity.SensorType;
import com.smartfishtank.notification.entity.Severity;
import java.time.OffsetDateTime;

/**
 * {@code GET /api/v1/alerts/{alertId}} 응답.
 *
 * <p>{@link AlertItem} 의 <b>상위 집합</b>이다. 목록에 있는 필드는 이름·의미·<b>타입</b>이 전부 같고
 * ({@code value} 는 목록과 마찬가지로 <b>문자열</b>이며 없으면 키가 빠진다)
 * {@code tankId} · {@code sensorType} · {@code severity} 가 더 붙는다.
 * 그래야 FE 가 목록에서 상세로 넘어갈 때 <b>같은 렌더링 코드를 재사용</b>할 수 있다 —
 * 두 응답의 필드 이름이 어긋나면 그 자체가 분기 하나다.
 *
 * <p>{@code measuredAt} 은 담지 않는다. Pico 시계가 +9시간 미래라
 * (실측 {@code clockSkewSeconds = 32398}) 못 믿는 값을 계약 표면에 두지 않는다.
 * DB {@code alert.measured_at} 에는 그대로 남아 있다(포렌식용).
 *
 * @param sensorType {@code type} 과 정보가 겹치지만 함께 준다. 센서와 무관한 알림은 {@code null} 이라
 *                   FE 가 둘 중 무엇으로 분기하든 맞게 된다
 * @param severity   처리 긴급도(3단계). {@code stage}(표시 등급 4단계)와 <b>다른 축</b>이다.
 *                   FE 는 지금 읽지 않지만 소리·진동을 긴급도로 나눌 때 정확히 이 축이다
 * @param hidden     <b>내가</b> 알림함에서 지웠나. 상세에만 있고 목록({@link AlertItem})에는 없다 —
 *                   목록에는 숨긴 항목이 애초에 실려오지 않아 언제나 {@code false} 일 값이라
 *                   넣으면 잡음만 된다.
 *                   <p>🔴 숨긴 알림을 열어도 <b>404 가 아니라 200</b> 이고 이 필드가 {@code true} 다.
 *                   푸시를 탭해서 들어오는 경로라 404 를 주면 앱이 오류 화면을 띄운다.
 *                   판단 근거 전체는 {@code AlertQueryService.getAlert} 에 있다.
 *                   FE 는 이 값이 참이면 "알림함에서 삭제한 알림입니다" 같은 안내를 덧붙이면 된다
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record AlertDetailResponse(
        Long alertId,
        Long tankId,
        String type,
        SensorType sensorType,
        Stage stage,
        Severity severity,
        AlertDirection direction,
        String title,
        String body,
        String value,
        String unit,
        boolean read,
        boolean hidden,
        OffsetDateTime triggeredAt
) {
}
