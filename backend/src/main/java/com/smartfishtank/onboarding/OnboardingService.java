package com.smartfishtank.onboarding;

import com.smartfishtank.common.exception.BusinessException;
import com.smartfishtank.common.exception.ErrorCode;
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

        if (request.salinity() != null) {
            repository.insertTankSetting(myTankId, request.salinity(), now);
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
