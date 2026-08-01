package com.smartfishtank.notification.entity;

/**
 * 무슨 일이 일어났는가 — <b>백엔드 내부 축</b>이다.
 *
 * <p>🔴 <b>이 값은 푸시 payload 에 실리지 않는다.</b> 2026-08-01 FE 알림 요청서로
 * {@code data.type} 은 {@link PushType}(센서명 축)으로 확정됐다. 예전에는 이 enum 을
 * 그대로 내보냈고, 그 흔적을 보고 되돌리지 마라 — 내부 축을 계약으로 쓰면 사건 종류를
 * 하나 늘리는 순간 FE 의 {@code switch} 가 깨진다.
 *
 * <p>이 축이 여전히 필요한 이유는 <b>억제 창을 고르는 기준</b>({@link #dedupProfile()})이고,
 * 문구를 만들 때 이상인지 회복인지를 가르는 축이기 때문이다.
 *
 * <h2>이 축에 담는 것은 "무슨 일이 일어났는가" 뿐이다</h2>
 *
 * 알림 정보는 <b>네 개의 독립 축</b>으로 나뉘어 있다. 어느 센서인지·어느 방향인지·
 * 얼마나 심각한지는 <b>여기 넣지 않는다.</b>
 *
 * <pre>
 * type        이 enum          무슨 일이 일어났는가        → FE 의 화면 분기
 * sensorType  {@link SensorType}  어느 센서인가                → FE 의 아이콘·라벨
 * direction   {@link Direction}   높은가 낮은가                → FE 의 문구 방향
 * severity    {@link Severity}    얼마나 심각한가              → FE 의 표시 강조
 * </pre>
 *
 * <p><b>왜 이렇게 쪼갰나</b> — {@code TEMP_HIGH} · {@code PH_LOW} 식으로 만들면
 * 센서 6종 × 방향 2 × 심각도 3 으로 조합이 폭발한다. 센서가 하나 늘 때마다 타입이 여러 개
 * 늘고 FE 의 {@code switch} 를 매번 고쳐야 한다. 직교 분해하면 <b>센서가 늘어도 FE 코드가
 * 바뀌지 않는다.</b> 그게 이 구조의 목적이다.
 *
 * <p>같은 이유로 {@code WATER_QUALITY_WARNING} / {@code WATER_QUALITY_CRITICAL} 을
 * 제거했다. 심각도를 타입에 섞어 넣은 형태였고, {@code SENSOR_ABNORMAL} + {@code severity}
 * 로 같은 정보를 표현할 수 있다. 나중에 HW 자동 조치 정보({@code actuator} ·
 * {@code actionBy})가 들어와도 <b>이 축을 건드리지 않고</b> 필드만 추가하면 된다.
 */
public enum NotificationType {

    /** 급여 완료 */
    FEEDING_DONE(DedupProfile.EVENT),

    /** 급여 실패 (사료 걸림, 기기 오류 등) */
    FEEDING_FAILED(DedupProfile.EVENT),

    /** 기기 연결 끊김 */
    DEVICE_OFFLINE(DedupProfile.CONNECTIVITY),

    /**
     * 센서값이 정상 범위를 벗어났다. {@code 정상 → 이상} 전이에 <b>1회</b>만 나간다.
     *
     * <p>센서는 5초 주기다. 이상치가 지속되는 동안 매번 보내면 시간당 720건이라
     * 이상 상태가 <i>유지</i>되는 중에는 보내지 않고 {@code alert.last_alert_at} 만 갱신한다.
     */
    SENSOR_ABNORMAL(DedupProfile.SENSOR),

    /**
     * 센서값이 정상으로 돌아왔다. {@code 이상 → 정상} 전이에 <b>1회</b>만 나간다.
     *
     * <p>이 알림은 <b>센서값 자체로 확인되므로 지금도 정직하게 보낼 수 있다.</b>
     * 반면 "쿨링팬을 가동해 수온을 낮췄습니다" 같은 조치 주체 표기는 아직 넣을 수 없다 —
     * 자동제어 주체가 HW 이고 액추에이터 상태를 실어올 {@code state} 토픽이 EC2 ACL 에
     * 없다(2026-07-30 실측). 확인할 수 없는 것을 단정하면 안 된다.
     */
    SENSOR_RECOVERED(DedupProfile.SENSOR),

    /**
     * 센서 자체가 고장났거나 값이 오지 않는다.
     *
     * <p>값이 범위를 벗어난 것과 <b>값을 믿을 수 없는 것</b>은 사용자가 할 행동이 다르다.
     * 앞은 어항을 손보는 것이고 뒤는 기기를 손보는 것이라 타입을 나눴다.
     * 이 타입에는 {@code direction} 을 넣지 않는다(높낮이가 의미 없다).
     */
    SENSOR_FAULT(DedupProfile.CONNECTIVITY);

    private final DedupProfile dedupProfile;

    NotificationType(DedupProfile dedupProfile) {
        this.dedupProfile = dedupProfile;
    }

    /**
     * 이 알림을 얼마나 오래 억제할지의 <b>분류</b>. 실제 분 값은 설정에 있다.
     *
     * <p>{@code SENSOR_FAULT} 가 {@code SENSOR} 가 아니라 {@code CONNECTIVITY} 인 이유 —
     * 값이 범위를 벗어난 것이 아니라 <b>값이 오지 않는</b> 상황이고, 그 원인은 네트워크·전원·
     * 배선이다. 실측된 기기 플래핑(수 분 단위 반복)과 성질이 같아서 짧은 창을 쓰면
     * 같은 폭탄이 된다.
     */
    public DedupProfile dedupProfile() {
        return dedupProfile;
    }
}
