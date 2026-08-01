package com.smartfishtank.alert;

import java.math.BigDecimal;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 판정 설정값 바인딩 (prefix {@code alert}).
 *
 * <h2>여유폭이란</h2>
 *
 * 임계는 도감 범위에 여유폭을 더해 세 구간으로 나뉜다.
 *
 * <pre>
 * 정상   도감 [min, max]
 * 주의   도감 밖, 여유폭 이내
 * 위험   여유폭도 벗어남
 * </pre>
 *
 * <h2>왜 고정값이고 비율이 아닌가</h2>
 *
 * 세 팀의 숫자가 <b>고정값 규칙 하나로 재현된다</b>(2026-08-01 실측).
 *
 * <pre>
 * 도감 흰동가리   24.0 ~ 26.0
 * HW 급여 재개선  26.0  =  도감 상한
 * HW 급여 잠금선  27.0  =  도감 상한 + 1.0
 * HW 에어펌프 ON  7.9   =  pH 도감 하한
 * FE 하드코딩 pH  7.6~8.6 = 도감 7.9~8.3 ± 0.3
 * </pre>
 *
 * 범위 비율(25% 등)로 계산하면 흰동가리 폭 2.0 × 25% = 0.5 라 상한이 26.5 가 되고
 * <b>HW 의 27.0 과 어긋난다.</b> 고정값만 실제 숫자와 맞는다.
 *
 * <h2>왜 application.yml 에 넣지 않았나</h2>
 *
 * {@code application.yml} 은 헤더에 적혀 있듯 {@code -42} 가 소유하는 공유 파일이고,
 * 여러 워크트리가 동시에 건드려 리베이스 충돌이 가장 잦은 파일이다.
 *
 * <p>같은 목적을 yml 없이 이루는 선례가 이미 있다 —
 * {@code SensorQueryService} 의 {@code @Value("${sensor.stale-threshold-seconds:60}")} 는
 * yml 에 항목이 없고 인라인 기본값만 있다. Spring 의 relaxed binding 이
 * 환경변수 {@code SENSOR_STALE_THRESHOLD_SECONDS} 를 자동으로 받아준다.
 *
 * <p>여기도 같다. {@code ALERT_MARGIN_TEMPERATURE} · {@code ALERT_MARGIN_PH} 로
 * <b>재배포만 하면 조정된다.</b> 공유 파일은 건드리지 않는다.
 */
@ConfigurationProperties(prefix = "alert")
public record AlertProperties(@DefaultValue Margin margin) {

    /**
     * 센서별 여유폭. 단위는 그 센서의 단위 그대로다(수온 ℃ · pH).
     *
     * <p>여기 없는 센서는 <b>판정 대상이 아니다.</b> 수위·보충수는 도감에 범위 자체가 없고
     * 값이 연속값이 아니라 상태 코드(0/1/2/9)라 ±여유폭 개념이 성립하지 않는다.
     * 염도는 도감에 범위가 있지만 센서가 없다({@code TelemetryPayload} 에 필드가 없다).
     */
    public record Margin(
            @DefaultValue("1.0") BigDecimal temperature,
            @DefaultValue("0.3") BigDecimal ph) {
    }
}
