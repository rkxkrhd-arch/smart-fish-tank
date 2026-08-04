package com.smartfishtank.notification.service;

import com.smartfishtank.common.exception.BusinessException;
import com.smartfishtank.common.exception.ErrorCode;
import com.smartfishtank.notification.dto.NotificationSettingResponse;
import com.smartfishtank.notification.dto.NotificationSettingUpdateRequest;
import com.smartfishtank.notification.entity.UserNotificationSetting;
import com.smartfishtank.notification.repository.UserNotificationSettingRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 사용자별 알림 설정의 조회·저장·기본행 생성.
 *
 * <p>이 클래스는 <b>화면용 상태</b>를 다룬다. 실제로 발송을 거르는 곳은
 * {@link AlertNotifier} 이고 거기서는 이 서비스를 거치지 않고 조인 한 번으로 끝낸다
 * (5초 주기 경로라 사용자마다 조회하면 N+1 이 난다).
 *
 * <p>두 경로가 <b>같은 fail-open 원칙</b>을 따르는 것이 중요하다 — 행이 없으면 양쪽 다
 * "전부 켜짐" 으로 읽는다. 어긋나면 화면에는 켜져 보이는데 알림은 안 오는 상태가 되고,
 * 사용자가 설정 화면 자체를 믿지 못하게 된다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class NotificationSettingService {

    private final UserNotificationSettingRepository repository;

    /**
     * 현재 설정. 행이 없으면 <b>전부 켜진 값</b>을 만들지 않고 그대로 내려준다.
     *
     * <p>조회하는 김에 행을 만들어 두는(lazy create) 방법을 쓰지 않았다 — GET 이 쓰기를 하면
     * {@code readOnly} 트랜잭션을 깨야 하고, 홈 화면이 부를 때마다 INSERT 경합이 생긴다.
     * 행은 온보딩과 PUT 두 곳에서만 생긴다.
     */
    public NotificationSettingResponse find(Long userId) {
        requireUser(userId);
        return repository.findById(userId)
                .map(NotificationSettingResponse::from)
                .orElseGet(NotificationSettingResponse::allEnabled);
    }

    /**
     * 전체 교체. 행이 없으면 만들고, 있으면 덮는다.
     *
     * <p>온보딩을 거치지 않은 사용자(시드·수동 INSERT·온보딩 이전 가입)도 여기서 행이 생긴다.
     * 그래서 "설정을 한 번이라도 저장했다면 행이 있다" 가 보장된다.
     */
    @Transactional
    public NotificationSettingResponse update(Long userId, NotificationSettingUpdateRequest request) {
        requireUser(userId);

        UserNotificationSetting setting = repository.findById(userId)
                .orElseGet(() -> UserNotificationSetting.allEnabled(userId));

        setting.replace(
                request.lowWaterRefill(),
                request.temperature(),
                request.salinity(),
                request.ph(),
                request.ammonia(),
                request.feeding(),
                request.behavior());

        UserNotificationSetting saved = repository.save(setting);
        log.info("[알림설정] 저장 (userId={} 수위={} 수온={} 염도={} pH={} 암모니아={} 급여={} 행동={})",
                userId, saved.isLowWaterRefill(), saved.isTemperature(), saved.isSalinity(),
                saved.isPh(), saved.isAmmonia(), saved.isFeeding(), saved.isBehavior());

        return NotificationSettingResponse.from(saved);
    }

    /**
     * 전부 켜진 기본행을 만든다. <b>온보딩이 사용자를 만들 때 같은 트랜잭션에서 부른다.</b>
     *
     * <p>기본행을 미리 만들어 두면 FE 가 "설정이 아직 없는 상태" 를 따로 처리하지 않아도 된다.
     * (없어도 fail-open 이라 동작은 하지만, 있는 편이 화면과 DB 가 일치해서 덜 헷갈린다)
     *
     * <p>여기에 사용자 존재 확인이 없는 이유 — 호출자가 방금 그 사용자를 만든 참이고,
     * 같은 트랜잭션이라 아직 커밋되지 않았다. 확인을 넣으면 자기가 만든 행을 못 볼 수 있다.
     * 잘못된 {@code userId} 는 FK 제약이 잡는다.
     *
     * <p>이 테이블의 지식을 소유 패키지 한 곳에 모으려고 여기에 둔다 —
     * {@code OnboardingRepository} 에 INSERT 문을 또 쓰면 컬럼이 늘 때 두 곳을 고쳐야 한다.
     */
    @Transactional
    public void createDefaults(Long userId) {
        repository.save(UserNotificationSetting.allEnabled(userId));
    }

    /**
     * 없는 사용자면 404.
     *
     * <p>생략하면 지워진 계정에도 <b>전부 켜진 기본값이 200 으로 나가서</b>
     * 앱이 그 계정을 살아 있다고 오해한다. {@code GET /users/{id}} 가 404 를 주는 것과 같은 이유다.
     */
    private void requireUser(Long userId) {
        if (repository.countUserById(userId) == 0) {
            throw new BusinessException(ErrorCode.USER_NOT_FOUND);
        }
    }
}
