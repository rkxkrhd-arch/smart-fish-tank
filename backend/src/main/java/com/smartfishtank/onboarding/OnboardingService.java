package com.smartfishtank.onboarding;

import com.smartfishtank.common.exception.BusinessException;
import com.smartfishtank.common.exception.ErrorCode;
import com.smartfishtank.notification.service.NotificationSettingService;
import com.smartfishtank.sensor.repository.TankBaselineRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

/**
 * 앱 스플래시가 쓰는 두 동작 — 온보딩 저장과 존재 확인.
 *
 * <p>로그인은 범위 밖이다. 앱이 저장한 {@code userId} 하나로 사람을 가른다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class OnboardingService {

    private static final String DEFAULT_TANK_NAME = "내 어항";
    private static final String DEFAULT_NICKNAME = "게스트";

    private final OnboardingRepository repository;

    /**
     * 알림 설정 기본행 생성용({@code -190}).
     *
     * <p>⚠️ 이 서비스는 JPA 를 쓰고 {@link OnboardingRepository} 는 JdbcTemplate 을 쓴다.
     * 같은 트랜잭션·같은 커넥션이라 섞여도 되지만 <b>flush 시점이 다르다</b> —
     * JdbcTemplate INSERT 는 즉시, JPA 는 커밋 직전이다. {@code user} 행을 JdbcTemplate 이
     * 먼저 넣으므로 FK 는 충족되고, 그 사실을 {@code OnboardingApiTest} 가 확인한다.
     */
    private final NotificationSettingService notificationSettingService;

    /**
     * 기준 염도 저장용({@code S15P11E205-252}).
     *
     * <p>{@link OnboardingRepository} 에 SQL 을 또 두지 않는 이유 — <b>SG → ppt 변환이
     * 두 벌이 된다.</b> 온보딩과 염도 수정 API 가 같은 컬럼에 같은 규칙으로 써야 하고,
     * 한쪽만 고쳐지면 SG 가 그대로 저장되는데 그 증상이 <b>무증상</b>이다
     * ({@code ThresholdBand.classify} 가 조용히 영원한 {@code CRITICAL} 을 돌려준다).
     * 그래서 그 컬럼의 소유자에게 맡긴다.
     */
    private final TankBaselineRepository tankBaselineRepository;

    /**
     * 하드웨어 어항을 못 찾았을 때 쓸 값.
     *
     * <p>대비책이 필요한 이유 — 수신 측인 {@code TelemetryService} 는 어항 번호를
     * <b>상수로</b> 들고 있다. {@code device} 시드가 없거나 DB 를 갈아엎어도
     * 센서 데이터는 여전히 그 번호로 들어온다. 조회 결과와 어긋나면
     * 증상이 <b>"홈 그래프가 빈다"</b> 하나뿐이라 원인 찾기가 매우 어렵다.
     */
    @Value("${app.sensor-tank-id:1}")
    private Long fallbackSensorTankId;

    /**
     * 온보딩 저장. 한 트랜잭션에서 네 테이블을 채운다.
     *
     * <pre>
     * 0) speciesId 전건 검증        INSERT 전에 먼저 한다
     * 1) user
     * 2) tank                       내 어항
     * 3) tank_member (내 어항)
     * 4) tank_member (센서 어항)     알림 수신용
     * 5) tank_livestock x N
     * </pre>
     *
     * <p><b>0 번을 먼저 하는 이유</b> — 어종 검증을 INSERT 뒤에 하면, 롤백이 걸리기 전까지
     * 고아 {@code user} 가 만들어졌다 사라진다. 앞에서 걸러야 되돌릴 것이 없다.
     */
    @Transactional
    public UserSessionResponse create(OnboardingCreateRequest request) {
        List<Long> speciesIds = request.livestock().stream()
                .map(OnboardingCreateRequest.Item::speciesId)
                .distinct()
                .toList();
        if (repository.countExistingSpecies(speciesIds) != speciesIds.size()) {
            throw new BusinessException(ErrorCode.SPECIES_NOT_FOUND);
        }

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        Long sensorTankId = resolveSensorTankId();

        String email = "anon-" + UUID.randomUUID() + "@e205.local";
        Long userId = repository.insertUser(email, DEFAULT_NICKNAME, now);
        Long myTankId = repository.insertTank(userId, DEFAULT_TANK_NAME, request.volumeLiter(), now);

        repository.insertTankMember(myTankId, userId, now);

        // 🔴 이 한 줄이 없으면 푸시 알림이 한 통도 나가지 않는다.
        //    AlertNotifier 는 PushTokenRepository.findFcmTokensByTankId 로 대상을 찾는데,
        //    그 쿼리가 tank_member 를 조인한다. 그리고 경보는 "센서 어항" 에서 생성된다.
        //    구성원이 아니면 빈 목록이 나오고 로그에 "대상 토큰 없음" 만 남는다 — 예외도 안 난다.
        repository.insertTankMember(sensorTankId, userId, now);

        // 알림 설정 기본행 — 전부 켜짐 (-190). 같은 트랜잭션이라 롤백되면 같이 사라진다.
        //
        // 없어도 발송은 된다(설정 행이 없으면 전부 켜진 것으로 보는 fail-open 이다).
        // 그래도 만드는 이유는 FE 가 "설정이 아직 없는 상태" 를 따로 처리하지 않게 하려는 것이다.
        //
        // 이 테이블의 지식은 notification 패키지가 소유한다 — OnboardingRepository 에
        // INSERT 문을 또 두면 컬럼이 늘 때 두 곳을 고쳐야 한다.
        notificationSettingService.createDefaults(userId);

        // 🔴 기준 염도는 센서 어항에 쓴다. myTankId 가 아니다 (S15P11E205-252).
        //
        //   TelemetryService 가 DEMO_TANK_ID(=1) 의 기준값만 읽는다. 예전에는 여기서
        //   myTankId(2~10)에 썼고, 그래서 저장은 성공하는데 아무도 읽지 않았다 —
        //   SALINITY 행이 0건이던 실제 원인이고, V20260804_248 이 tank 1 에 상수를 박아
        //   임시로 메웠다. 그 상수는 온보딩 기본값 SG 1.023 의 환산값이라
        //   사용자가 다른 값을 넣어도 계산에는 반영되지 않았다.
        //
        //   물리 수조가 하나이므로 그 수조의 기준 염도도 하나여야 맞다. 온보딩에서
        //   실제 수조를 재서 넣는 값이 바로 그것이고, 여러 사용자가 온보딩하면
        //   마지막에 재서 넣은 값이 이긴다 — 데모 어항을 공유하는 구조에서는 그게 정직하다.
        //
        //   ⚠️ salinity 는 선택값이라 안 보내면 아무것도 쓰지 않는다. 0 이나 기본값으로
        //      덮으면 앞서 실제로 재서 넣은 기준값이 사라진다.
        if (request.salinity() != null) {
            tankBaselineRepository.upsertBaselineFromSg(sensorTankId, request.salinity(), now);
        }

        for (OnboardingCreateRequest.Item item : request.livestock()) {
            repository.insertLivestock(myTankId, item.speciesId(), item.quantityOrDefault(), now);
        }

        log.info("[onboarding] 사용자 생성 (userId={} myTankId={} sensorTankId={} 어종={}종 용량={}L 염도={})",
                userId, myTankId, sensorTankId, speciesIds.size(), request.volumeLiter(), request.salinity());

        return new UserSessionResponse(userId, myTankId, sensorTankId);
    }

    /**
     * 앱이 저장해 둔 {@code userId} 가 아직 살아 있는지 확인한다.
     *
     * <p>필요한 이유 — 서버 재배포나 DB 초기화가 있으면 앱에는 번호가 남아 있는데
     * 서버에는 없는 상태가 된다. 확인이 없으면 홈 화면의 API 가 전부 깨진다.
     * 404 를 주면 앱이 조용히 온보딩으로 되돌린다.
     */
    public UserSessionResponse find(Long userId) {
        if (!repository.existsUser(userId)) {
            throw new BusinessException(ErrorCode.USER_NOT_FOUND);
        }
        Long myTankId = repository.findMyTankId(userId).orElse(null);
        return new UserSessionResponse(userId, myTankId, resolveSensorTankId());
    }

    private Long resolveSensorTankId() {
        return repository.findSensorTankId().orElseGet(() -> {
            log.warn("[onboarding] ACTIVE 상태의 device 행이 없다 — 설정값으로 대체한다 "
                    + "(app.sensor-tank-id={}). 센서 데이터가 다른 어항으로 들어오고 있으면 "
                    + "홈 그래프가 빈 채로 보인다.", fallbackSensorTankId);
            return fallbackSensorTankId;
        });
    }
}
