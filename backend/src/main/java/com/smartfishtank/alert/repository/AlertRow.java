package com.smartfishtank.alert.repository;

import com.smartfishtank.alert.domain.AlertDirection;
import com.smartfishtank.alert.domain.AlertType;
import com.smartfishtank.alert.domain.Stage;
import com.smartfishtank.notification.entity.SensorType;
import com.smartfishtank.notification.entity.Severity;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * {@code alert} 한 행에 읽음 여부를 붙인 <b>날것</b>.
 *
 * <p>DTO 가 아니다. 컬럼을 그대로 담고 표시용 가공(제목 복원 · 단위 · 시각 변환)은 하지 않는다.
 * 그 일은 {@code AlertQueryService} 가 한다 — SQL 이 표시 규칙을 알면 둘을 따로 못 고친다.
 *
 * @param sensorType    {@code notification} 쪽 enum 이다(6값). {@code sensor} 쪽(5값)이 아니다 —
 *                      DB {@code alert.sensor_type} 이 6값이라 이쪽이어야 한다.
 *                      센서와 무관한 알림은 {@code null}
 * @param triggeredAt   <b>UTC</b> 다. 오프셋 변환은 서비스 계층에서 한다
 * @param measuredValue 암모니아·기기 알림은 {@code null}
 */
public record AlertRow(
        Long alertId,
        Long tankId,
        AlertType alertType,
        SensorType sensorType,
        Severity severity,
        Stage stage,
        AlertDirection direction,
        String message,
        LocalDateTime triggeredAt,
        BigDecimal measuredValue,
        boolean read
) {
}
