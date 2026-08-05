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
     * 기기 연결 복구. {@code 오프라인 → 온라인} 전이에 <b>1회</b>만 나간다({@code S15P11E205-230}).
     *
     * <h2>🔴 왜 {@link #DEVICE_OFFLINE} 을 재사용하지 않고 값을 하나 더 만들었나</h2>
     *
     * 억제기 키가 {@code (tankId, type, sensorType)} 이라 <b>같은 타입을 쓰면 끊김과 복구가
     * 60분 창을 공유한다.</b> 그러면 둘 중 하나가 반드시 망가진다.
     *
     * <pre>
     * 창을 지키면       끊김 12분 뒤의 복구가 조용히 삼켜진다 — 복구 알림이 사실상 안 나간다
     * 쿨타임을 우회하면 복구 발송이 창을 60분 뒤로 다시 민다. 그 뒤 40분 안에 재차 끊기면
     *                   끊김 알림이 막히고, <b>사용자에게 남은 마지막 메시지가 "복구되었습니다"
     *                   인 채로 기기는 죽어 있다</b> — 침묵보다 나쁘다. 거짓이기 때문이다
     * </pre>
     *
     * 값을 나누면 두 방향이 각자의 창을 갖고 두 문제가 동시에 사라진다.
     *
     * <p>FE 축({@link PushType})은 {@code DEVICE_OFFLINE} 하나로 접힌다 —
     * {@code FEEDING_DONE}/{@code FEEDING_FAILED} 가 {@code FEEDING} 으로 접히는 것과 같다.
     * 끊김인지 복구인지는 {@code stage} 가 말한다(<b>{@code NORMAL} 이면 복귀</b>).
     */
    DEVICE_ONLINE(DedupProfile.CONNECTIVITY),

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
    SENSOR_FAULT(DedupProfile.CONNECTIVITY),

    /**
     * AI 비전이 이상 행동을 잡았다({@code S15P11E205-259}).
     *
     * <p>판정은 AI 파트가 하고({@code LOW}/{@code HIGH}) 우리는 <b>전이할 때만</b> 낸다.
     * 방향은 {@code direction}({@code UP}/{@code DOWN}) 축이 들고 있다 — 이 타입에 담지 않는다.
     * {@link NotificationType} 클래스 주석의 "직교 분해" 원칙 그대로다.
     *
     * <p>{@link DedupProfile#EVENT} 인 이유 — 발송 자체가 이미 상태 전이 + 최소 유지시간으로
     * 어항당 10분에 1건이 상한이다. 5초 주기 값 자체를 억제하는 {@code SENSOR} 프로파일과
     * 성질이 다르다.
     */
    BEHAVIOR_ABNORMAL(DedupProfile.EVENT),

    /**
     * AI 비전이 본 이상 행동이 해소됐다. {@code 이상 → 정상} 전이에 <b>1회</b>만 나간다.
     *
     * <h2>🔴 왜 {@link #BEHAVIOR_ABNORMAL} 을 재사용하지 않나</h2>
     *
     * {@link #DEVICE_ONLINE} 이 값을 따로 가진 이유와 같다 — 억제기 키가
     * {@code (tankId, type, sensorType)} 이라 <b>같은 타입이면 이상과 해소가 창을 공유</b>한다.
     * 그러면 해소 알림이 삼켜지거나, 우회시키면 다음 이상 알림이 막힌다.
     *
     * <p>이 알림을 낼 수 있는 것은 AI 가 {@code NORMAL} 을 <b>5초마다 계속 보내기 때문</b>이다
     * (2026-08-05 확인). 이상일 때만 보내는 계약이었다면 해소 시점을 알 방법이 없어
     * 타임아웃을 우리가 만들어야 했다.
     */
    BEHAVIOR_RECOVERED(DedupProfile.EVENT);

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
