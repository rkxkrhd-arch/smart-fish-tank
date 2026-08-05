package com.smartfishtank.alert.domain;

/**
 * {@code alert.alert_type} ENUM 과 값·순서가 일치한다.
 *
 * <pre>
 * V1__init.sql                   WATER_QUALITY · LEAK · SENSOR · DEVICE · BEHAVIOR
 * V20260730_1   (S15P11E205-107) BEHAVIOR 제거
 * V20260801_1   (S15P11E205-186) FEEDING 추가
 * V20260806_259_2 (S15P11E205-259) BEHAVIOR 재추가 → <b>현재 6값</b>
 * </pre>
 *
 * <p>🔴 값은 반드시 <b>끝에</b> 붙인다. ENUM 은 내부적으로 1부터의 정수로 저장돼 순서가 곧 값이다.
 * {@code BEHAVIOR} 가 {@code FEEDING} 뒤에 오는 이유가 이것이다 — V1 에서는 5번이었지만
 * 한 번 제거됐다 돌아왔으므로 <b>옛 자리로 되돌리면 안 된다.</b>
 *
 * <p>⚠️ 그리고 {@code MODIFY COLUMN} 은 목록을 <b>통째로 교체</b>한다. 값을 늘릴 때 기존 값을
 * 하나라도 빠뜨리면 그 값이 사라지고 뒤 값들의 정수 매핑이 밀린다 — 2026-08-05 에
 * {@code FEEDING} 을 빠뜨린 목록이 실제로 넘어왔었다(V20260806_259_2 주석).
 *
 * <p>⚠️ {@code ddl-auto: validate} 는 <b>ENUM 의 값 목록을 검사하지 않는다</b>(Hibernate 는
 * enum 과 varchar 를 동등하게 본다). 여기에 DB 에 없는 값을 추가해도 부팅은 통과하고,
 * 그 값을 INSERT 하는 순간에야 {@code Data truncated for column} 으로 터진다.
 * 값을 늘리려면 반드시 마이그레이션을 먼저 넣어라.
 *
 * <h2>수온·pH·암모니아가 전부 {@code WATER_QUALITY} 인 이유</h2>
 *
 * 어느 센서인지는 {@code sensor_type} 축이 말한다. 두 축에 같은 정보를 넣으면
 * 불일치할 때 무엇을 믿을지 FE 가 분기해야 한다.
 *
 * <p>수위에 {@code LEAK} 을 쓰면 안 된다 — 증발일 수도 있어 거짓말이 된다.
 */
public enum AlertType {

    /** 수질·환경 센서값 이상. 수온·pH·암모니아가 전부 여기 해당한다. */
    WATER_QUALITY,

    /** 누수. 지금은 판정 주체가 없다. */
    LEAK,

    /** 센서 자체의 고장·미수신. */
    SENSOR,

    /** 기기 연결 문제. */
    DEVICE,

    /**
     * 급여. FE 알림 요청서로 추가됐다.
     *
     * <p>지금 이 값을 쓰는 코드는 없다 — 급여 사건의 원천은 {@code actuator_event} 이고
     * 그쪽은 {@code S15P11E205-195} 소유다. 스키마를 먼저 열어 두는 것이다.
     */
    FEEDING,

    /**
     * AI 비전이 잡은 이상 행동. 원천은 {@code vision_result.abnormal_behavior} 다.
     *
     * <h2>🔴 -107 이 지웠던 값이다. 다시 지우기 전에 읽어라</h2>
     *
     * V20260730_1 이 이 값을 제거하며 적은 사유는 <i>"트리거 소스인
     * {@code vision_result.abnormal_behavior} 가 사라져 영원히 만들어질 수 없는 값"</i> 이었다.
     * 2026-08-05 에 그 전제가 사라졌다 — AI 파트가 판정 주체로 확정됐고
     * ({@code LOW}·{@code NORMAL}·{@code HIGH}) 컬럼도 함께 복구했다({@code S15P11E205-259}).
     *
     * <p><b>지우려면 판정 주체가 어디로 갔는지부터 확인해라.</b> 그때는 없었고 지금은 있다.
     *
     * <h2>이 값이 없으면 상세 화면에 갈 수 없다</h2>
     *
     * 활동량 알림은 센서가 아니라 비전 결과라 {@code sensor_type} 이 {@code null} 이다. 그러면
     * {@code AlertTypeResolver.resolve} 가 센서 분기를 건너뛰어 <b>{@code alertType} 이 유일한
     * 식별자</b>가 되고, FE 는 그 값이 정확히 {@code "BEHAVIOR"} 일 때만 상세로 보낸다
     * ({@code notification-card.tsx} 의 {@code DETAIL_TYPE}). 다른 값을 재활용하면 알림은
     * 나가지만 LLM 해설과 활동량 그래프를 열 수 없다.
     */
    BEHAVIOR
}
