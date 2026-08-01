package com.smartfishtank.tank;

import com.smartfishtank.common.exception.BusinessException;
import com.smartfishtank.common.exception.ErrorCode;
import com.smartfishtank.user.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

/**
 * 어항 조회·생성 로직.
 *
 * <p>클래스 기본은 읽기 전용 트랜잭션이고, 쓰기 메서드만 @Transactional 로
 * 덮어쓴다(LivestockService 와 같은 방식).
 *
 * <p>권한 기준은 tank.owner_id 가 아니라 <b>tank_member</b> 다. 소유권이 두 곳에
 * 중복돼 있지만(통합은 발표 후로 미룸) 조회·권한 검사는 tank_member 로 통일하기로 했고,
 * 알림 수신자를 찾는 PushTokenRepository 도 tank_member 만 조인한다.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TankService {

    private final TankRepository tankRepository;
    private final TankMemberRepository tankMemberRepository;
    private final UserRepository userRepository;

    /**
     * 내가 속한 어항 목록.
     *
     * <p>두 단계로 조회한다 — tank_member 에서 내 tankId 를 모으고, 그 id 들로 어항을 읽는다.
     * 조인 한 방으로도 되지만 두 단계가 읽기 쉽고, 목록 크기가 사용자당 몇 개 수준이라
     * 쿼리 두 번이 문제가 되지 않는다.
     */
    public List<TankResponse> getMyTanks(Long userId) {
        List<Long> tankIds = tankMemberRepository.findByUserId(userId).stream()
                .map(TankMember::getTankId)
                .toList();

        // 빈 목록으로 IN 절을 만들지 않는다. 소속된 어항이 없으면 조회할 것도 없다.
        if (tankIds.isEmpty()) {
            return List.of();
        }

        return tankRepository.findByTankIdInOrderByCreatedAtDesc(tankIds).stream()
                .map(TankResponse::from)
                .toList();
    }

    /** 어항 1건. 없으면 TANK_NOT_FOUND(404), 내 어항이 아니면 TANK_FORBIDDEN(403). */
    public TankResponse getTank(Long tankId, Long userId) {
        Tank tank = tankRepository.findById(tankId)
                .orElseThrow(() -> new BusinessException(ErrorCode.TANK_NOT_FOUND));

        verifyMember(tankId, userId);

        return TankResponse.from(tank);
    }

    /**
     * 어항 등록.
     *
     * <p><b>tank 와 tank_member 를 반드시 함께 저장한다.</b> tank_member 행이 없으면
     * 알림 수신자를 찾는 쿼리(alert → tank_member → user → push_token)가 끊겨서
     * 본인이 만든 어항인데 본인에게 알림이 가지 않는다. 이 도메인의 조회·권한 검사도
     * tank_member 기준이라 방금 만든 어항이 내 목록에 나오지 않는다.
     *
     * <p>DB 가 이걸 강제하지 않는다 — tank 만 INSERT 해도 에러가 안 나서 조용히 틀린다.
     * @Transactional 로 묶어서 둘째 INSERT 가 실패하면 첫째도 되돌린다.
     *
     * @throws BusinessException 사용자가 없으면 USER_NOT_FOUND(404)
     */
    @Transactional
    public TankResponse create(Long userId, TankCreateRequest request) {
        // tank.owner_id 에 FK 가 걸려 있어 없는 사용자면 INSERT 가 실패한다.
        // 그대로 두면 DB 예외가 500 으로 새어 나가므로 먼저 걸러 404 를 준다.
        if (!userRepository.existsById(userId)) {
            throw new BusinessException(ErrorCode.USER_NOT_FOUND);
        }

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);   // BE-NFR-010: UTC 기준

        Tank tank = tankRepository.save(Tank.builder()
                .ownerId(userId)
                .name(request.name())
                .tankSize(request.tankSize())
                .volumeLiter(request.volumeLiter())
                .setupDate(request.setupDate())
                .description(request.description())
                .createdAt(now)
                .updatedAt(now)
                .build());

        tankMemberRepository.save(TankMember.builder()
                .tankId(tank.getTankId())
                .userId(userId)
                .createdAt(now)
                .build());

        return TankResponse.from(tank);
    }

    /**
     * 수정 — 보낸 항목만 반영한다.
     *
     * <p>save() 를 부르지 않는다. @Transactional 안에서 조회한 엔티티는 JPA 가 감시하고 있어
     * 값이 바뀌면 커밋할 때 UPDATE 를 자동으로 만든다(더티 체킹).
     */
    @Transactional
    public TankResponse update(Long tankId, Long userId, TankUpdateRequest request) {
        Tank tank = tankRepository.findById(tankId)
                .orElseThrow(() -> new BusinessException(ErrorCode.TANK_NOT_FOUND));

        verifyMember(tankId, userId);

        tank.update(request.name(), request.tankSize(), request.volumeLiter(),
                request.setupDate(), request.description(),
                LocalDateTime.now(ZoneOffset.UTC));   // BE-NFR-010: UTC 기준

        return TankResponse.from(tank);
    }

    /**
     * 삭제 — <b>연결된 데이터가 없는 어항만</b> 지울 수 있다.
     *
     * <p>tank 를 참조하는 테이블이 10개다(device · sensor_reading · alert · tank_livestock ·
     * actuator · feeding_schedule · ai_report · vision_result · device_command · tank_setting).
     * 이걸 전부 대신 지우면 삭제 한 번으로 남의 도메인 데이터까지 날아간다. 그래서
     * 자동 삭제는 tank_member 하나만 한다 — 구성원 관계는 어항 자체의 정보라서다.
     *
     * <p>나머지가 하나라도 남아 있으면 DB 가 FK 로 막고, 그걸 409 로 바꿔 돌려준다.
     * 개별 테이블을 일일이 세는 대신 DB 의 제약을 그대로 쓰는 이유는, 나중에 어항을
     * 참조하는 테이블이 늘어도 이 코드를 고칠 필요가 없기 때문이다.
     *
     * @throws BusinessException 어항이 없으면 TANK_NOT_FOUND(404),
     *                           내 어항이 아니면 TANK_FORBIDDEN(403),
     *                           연결된 데이터가 있으면 TANK_HAS_DEPENDENTS(409)
     */
    @Transactional
    public void delete(Long tankId, Long userId) {
        Tank tank = tankRepository.findById(tankId)
                .orElseThrow(() -> new BusinessException(ErrorCode.TANK_NOT_FOUND));

        verifyMember(tankId, userId);

        tankMemberRepository.deleteByTankId(tankId);

        try {
            tankRepository.delete(tank);
            // flush 로 지금 DELETE 를 보낸다. 없으면 커밋 시점에 FK 위반이 터져
            // 이 try 를 벗어나고 500 이 된다.
            tankRepository.flush();
        } catch (DataIntegrityViolationException e) {
            // 예외를 던지면 트랜잭션이 롤백되어 위에서 지운 tank_member 도 되살아난다.
            throw new BusinessException(ErrorCode.TANK_HAS_DEPENDENTS);
        }
    }

    /**
     * 이 사용자가 어항의 구성원인지 검사한다.
     *
     * <p>이게 없으면 /api/v1/tanks/99 처럼 번호만 바꿔서 남의 어항을 조회할 수 있다.
     *
     * @throws BusinessException 구성원이 아니면 TANK_FORBIDDEN(403)
     */
    private void verifyMember(Long tankId, Long userId) {
        if (!tankMemberRepository.existsByTankIdAndUserId(tankId, userId)) {
            throw new BusinessException(ErrorCode.TANK_FORBIDDEN);
        }
    }
}
