package com.smartfishtank.alert.service;

import com.smartfishtank.alert.dto.AlertDetailResponse;
import com.smartfishtank.alert.dto.AlertItem;
import com.smartfishtank.alert.dto.AlertListResponse;
import com.smartfishtank.alert.dto.UnreadCountResponse;
import com.smartfishtank.alert.repository.AlertQueryRepository;
import com.smartfishtank.alert.repository.AlertRow;
import com.smartfishtank.common.exception.BusinessException;
import com.smartfishtank.common.exception.ErrorCode;
import com.smartfishtank.notification.entity.SensorType;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 알림 조회·읽음 처리.
 *
 * <h2>표시 규칙이 모이는 곳</h2>
 *
 * 저장된 컬럼을 FE 계약으로 옮기는 가공이 전부 여기 있다 —
 * 제목 복원 · {@code type} 축 변환 · 단위 · 소수 자리수 · 시각 오프셋.
 * SQL(저장소)은 컬럼만 알고, DTO 는 모양만 안다.
 *
 * <h2>🔴 {@code alert.status} 를 읽지 않는다</h2>
 *
 * 읽음은 {@code alert_read} 가 소유한다. {@code status} 는 전부 {@code OPEN} 으로만 INSERT 되고
 * 아무도 바꾸지 않아, 그것으로 세면 <b>모든 알림이 안 읽음</b>으로 나온다.
 */
@Service
@RequiredArgsConstructor
public class AlertQueryService {

    /**
     * 응답 시각의 오프셋.
     *
     * <p>{@code ZoneId.of("Asia/Seoul")} 이 아니라 고정 오프셋을 쓴다. 한국은 서머타임이 없어
     * {@code +09:00} 이 언제나 참이고, 고정값이면 <b>서버 TZ 설정에 결과가 흔들리지 않는다.</b>
     * 지역 규칙을 끌어오면 컨테이너의 {@code TZ} 가 바뀔 때 조용히 달라진다.
     */
    private static final ZoneOffset KST = ZoneOffset.ofHours(9);

    /** 한 페이지 기본 크기. */
    private static final int DEFAULT_SIZE = 20;

    /**
     * 한 페이지 상한. 넘으면 <b>잘라서</b> 응답의 {@code size} 에 실제 적용값을 담는다.
     *
     * <p>400 으로 막지 않는 이유 — 알림 목록은 사용자가 문제를 확인하러 오는 화면이라
     * 파라미터 하나 때문에 아무것도 안 보이는 쪽이 더 나쁘다. 대신 무엇이 적용됐는지 되돌려준다.
     */
    private static final int MAX_SIZE = 100;

    private final AlertQueryRepository repository;
    private final TankAccessGuard tankAccessGuard;

    /** 어항의 알림 목록. 최신순이며 {@code page} 는 0-based 다. */
    @Transactional(readOnly = true)
    public AlertListResponse getAlerts(long tankId, long userId, Integer page, Integer size) {
        verifyMember(tankId, userId);

        int pageNumber = page == null || page < 0 ? 0 : page;
        int pageSize = size == null || size < 1 ? DEFAULT_SIZE : Math.min(size, MAX_SIZE);

        List<AlertItem> items = repository.findPage(tankId, userId, pageNumber, pageSize).stream()
                .map(this::toItem)
                .toList();

        // 🔴 총 개수도 숨김을 반영해야 한다. 목록만 걸러내고 여기를 그대로 두면
        // content 는 비었는데 totalPages·hasNext 가 살아남아 FE 가 빈 페이지를 계속 부른다.
        return AlertListResponse.of(items, pageNumber, pageSize, repository.countVisible(tankId, userId));
    }

    /**
     * 알림 하나. 그 알림이 달린 어항의 구성원만 볼 수 있다.
     *
     * <h2>🔴 내가 <b>숨긴</b> 알림도 200 이다. 404 가 아니다</h2>
     *
     * 목록에서 지운 알림을 열면 {@code hidden: true} 가 붙은 정상 응답이 나간다.
     * 넷을 저울질한 결과다.
     *
     * <pre>
     * ① 푸시 딥링크가 이 경로의 주된 진입점이다.
     *    AlertPipeline 이 푸시 payload 에 alertId 를 싣고 지속 알림은 그 id 를 재사용한다.
     *    알림함에서 지워도 안드로이드 알림 서랍의 옛 푸시는 그대로 남아 있고,
     *    그걸 탭하면 여기가 불린다. 404 를 주면 멀쩡히 존재하는 알림인데 앱이 오류 화면을 띄운다.
     *
     * ② 404(A001)는 이미 다른 뜻이다 — "그 행이 없다".
     *    여기에 "네가 숨겼다" 를 겹치면 FE 가 <b>낡은 alertId 라 목록을 다시 받아야 하는 상황</b>과
     *    <b>내가 지운 것</b>을 구별할 수 없다. TankAccessGuard 가 404/403 을 굳이 가른 것과 같은 이유다.
     *
     * ③ 숨김은 알림의 생명주기가 아니라 <b>목록 뷰의 사용자 설정</b>이다.
     *    alert 행을 일부러 살려두는 것(Redis JudgeState.alertId · ai_report.alert_id)이
     *    이 기능의 전제인데, 정본 리소스가 뷰 설정 때문에 사라지면 그 전제를 스스로 뒤집는다.
     *
     * ④ 200 이면 FE 가 무언가 보여줄 수 있다 — 내용 + "알림함에서 삭제한 알림입니다" 안내.
     *    404 면 아무것도 못 한다.
     * </pre>
     *
     * <p>대신 <b>목록·개수에서는 확실히 뺀다.</b> 사용자가 "지웠는데 남아 있다" 고 느끼는 곳은
     * 알림함이지 딥링크로 연 상세 화면이 아니다.
     */
    @Transactional(readOnly = true)
    public AlertDetailResponse getAlert(long alertId, long userId) {
        AlertRow row = findAlert(alertId, userId);
        verifyMember(row.tankId(), userId);

        return new AlertDetailResponse(
                row.alertId(),
                row.tankId(),
                AlertTypeResolver.resolve(row.alertType(), row.sensorType()),
                row.sensorType(),
                row.stage(),
                row.severity(),
                row.direction(),
                title(row),
                row.message(),
                value(row),
                unit(row),
                row.read(),
                row.hidden(),
                triggeredAt(row));
    }

    /**
     * 읽음으로 표시한다. 이미 읽었어도 200 이다 — 멱등이라 FE 가 재시도를 두려워할 필요가 없다.
     *
     * <p>존재 확인을 먼저 한다. 없는 알림에 조용히 성공을 돌려주면 FE 는 읽음 처리가 된 줄 알고
     * 배지를 줄이는데 서버에는 아무 기록이 없다.
     */
    @Transactional
    public void markAsRead(long alertId, long userId) {
        AlertRow row = findAlert(alertId, userId);
        verifyMember(row.tankId(), userId);

        // 읽은 시각은 서버가 찍는다. 기기 시계를 믿지 않는다(Pico 는 +9시간 미래다).
        // alert.triggered_at 과 같은 정밀도(밀리초)로 자른다 — DB 가 DATETIME(3) 이라
        // 자르지 않으면 나노초가 저장 시점에 반올림돼 값이 미묘하게 달라진다.
        repository.markRead(alertId, userId,
                LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS));
    }

    /** 홈 화면 배지용 안 읽은 개수. */
    @Transactional(readOnly = true)
    public UnreadCountResponse getUnreadCount(long tankId, long userId) {
        verifyMember(tankId, userId);
        return new UnreadCountResponse(repository.countUnread(tankId, userId));
    }

    // ---------------------------------------------------------------- 내부

    private AlertRow findAlert(long alertId, long userId) {
        return repository.findById(alertId, userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ALERT_NOT_FOUND));
    }

    /** 어항 구성원인지 확인한다. 근거와 404/403 구분은 {@link TankAccessGuard} 에 있다. */
    private void verifyMember(long tankId, long userId) {
        tankAccessGuard.verifyMember(tankId, userId);
    }

    private AlertItem toItem(AlertRow row) {
        return new AlertItem(
                row.alertId(),
                AlertTypeResolver.resolve(row.alertType(), row.sensorType()),
                row.stage(),
                row.direction(),
                title(row),
                row.message(),
                value(row),
                unit(row),
                row.read(),
                triggeredAt(row));
    }

    private String title(AlertRow row) {
        return AlertTitleResolver.resolve(row.alertType(), row.sensorType(), row.stage(), row.direction());
    }

    /**
     * 표시할 값. <b>문자열이다</b>(2026-08-02 FE 요청서로 확정).
     *
     * <p>{@code DECIMAL(10,4)} 를 그대로 내보내면 {@code 26.5000} 이 된다. 센서마다 의미 있는
     * 자리수로 고정한다 — 푸시 payload 쪽({@code AlertPipeline.num})과 <b>완전히 같은 처리</b>다.
     *
     * <h2>왜 숫자가 아닌가</h2>
     *
     * 앱이 한 개념을 두 이름·두 타입으로 다루지 않게 하려는 것이다.
     * {@code triggeredAt} 을 푸시와 같은 이름으로 맞춘 것과 같은 취지다.
     *
     * <p>부수적으로 <b>자리수가 살아남는다.</b> JSON 숫자로 보내면 {@code 26.0} 이
     * JavaScript 에서 {@code 26} 이 되어(소수점이 지워진다) 같은 사건인데 푸시는 "26.0℃",
     * 목록은 "26℃" 로 보인다. 문자열이면 두 경로가 같은 값이다.
     *
     * <p>{@code null} 이면 응답에서 <b>키가 빠진다</b>({@code AlertItem} 의
     * {@code @JsonInclude(NON_NULL)}). 푸시 payload 도 같은 방식이라 일관된다.
     */
    private String value(AlertRow row) {
        if (row.measuredValue() == null || row.sensorType() == null) {
            return null;
        }
        return row.measuredValue()
                .setScale(row.sensorType().scale(), RoundingMode.HALF_UP)
                .toPlainString();
    }

    /**
     * 표시용 단위 기호.
     *
     * <p>pH·암모니아는 <b>빈 문자열</b>이다. 단위가 없는 값이라서 그렇고 {@code null} 이 아니다 —
     * 키가 있다 없다 하면 FE 가 그것부터 분기해야 한다.
     */
    private String unit(AlertRow row) {
        SensorType sensorType = row.sensorType();
        return sensorType == null ? "" : sensorType.unitSymbol();
    }

    /**
     * UTC 저장값 → 한국 시각 오프셋 표기.
     *
     * <p>값이 가리키는 순간은 그대로고 표기만 바뀐다({@code withOffsetSameInstant}).
     * {@code atOffset(KST)} 를 쓰면 UTC 벽시계에 {@code +09:00} 딱지만 붙어 <b>9시간 미래</b>가 된다.
     */
    private OffsetDateTime triggeredAt(AlertRow row) {
        LocalDateTime utc = row.triggeredAt();
        return utc == null ? null : utc.atOffset(ZoneOffset.UTC).withOffsetSameInstant(KST);
    }
}
