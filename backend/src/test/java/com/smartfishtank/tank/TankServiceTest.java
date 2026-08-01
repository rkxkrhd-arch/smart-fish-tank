package com.smartfishtank.tank;

import com.smartfishtank.common.exception.BusinessException;
import com.smartfishtank.common.exception.ErrorCode;
import com.smartfishtank.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * TankService 단위 테스트. 리포지토리를 mock 으로 대체해 DB 없이 분기만 검증한다.
 *
 * <p>가장 중요한 것은 <b>등록 시 tank_member 가 함께 저장되는가</b> 다.
 * 빠뜨려도 DB 가 막아주지 않아서 조용히 틀리는 지점이라, 테스트로 고정해둔다.
 */
class TankServiceTest {

    private static final Long 나 = 1L;
    private static final Long 남 = 999L;
    private static final Long 어항ID = 10L;

    private TankRepository tankRepository;
    private TankMemberRepository tankMemberRepository;
    private UserRepository userRepository;
    private TankService service;

    @BeforeEach
    void setUp() {
        tankRepository = mock(TankRepository.class);
        tankMemberRepository = mock(TankMemberRepository.class);
        userRepository = mock(UserRepository.class);
        service = new TankService(tankRepository, tankMemberRepository, userRepository);
    }

    private Tank 어항(Long id, Long ownerId) {
        return Tank.builder()
                .tankId(id)
                .ownerId(ownerId)
                .name("테스트 어항")
                .tankSize(TankSize.CUBE_45)
                .volumeLiter(100)
                .setupDate(LocalDate.of(2026, 7, 29))
                .description("설명")
                .createdAt(LocalDateTime.of(2026, 7, 29, 0, 0))
                .updatedAt(LocalDateTime.of(2026, 7, 29, 0, 0))
                .build();
    }

    // ── 등록 ─────────────────────────────────────────────────────────────

    @Test
    @DisplayName("어항을 만들면 tank_member 에 소유자 행이 함께 저장된다")
    void 등록하면_구성원도_함께_저장된다() {
        when(userRepository.existsById(나)).thenReturn(true);
        when(tankRepository.save(any(Tank.class))).thenReturn(어항(어항ID, 나));

        service.create(나, new TankCreateRequest("새 어항", TankSize.CUBE_30, 60,
                LocalDate.of(2026, 8, 1), "설명"));

        ArgumentCaptor<TankMember> 저장된구성원 = ArgumentCaptor.forClass(TankMember.class);
        verify(tankMemberRepository).save(저장된구성원.capture());

        assertThat(저장된구성원.getValue().getTankId()).isEqualTo(어항ID);
        assertThat(저장된구성원.getValue().getUserId()).isEqualTo(나);
    }

    @Test
    @DisplayName("등록 시 소유자는 요청 본문이 아니라 호출한 사용자로 정해진다")
    void 등록하면_소유자는_호출자다() {
        when(userRepository.existsById(나)).thenReturn(true);
        when(tankRepository.save(any(Tank.class))).thenReturn(어항(어항ID, 나));

        service.create(나, new TankCreateRequest("새 어항", null, null, null, null));

        ArgumentCaptor<Tank> 저장된어항 = ArgumentCaptor.forClass(Tank.class);
        verify(tankRepository).save(저장된어항.capture());

        assertThat(저장된어항.getValue().getOwnerId()).isEqualTo(나);
        assertThat(저장된어항.getValue().getName()).isEqualTo("새 어항");
    }

    @Test
    @DisplayName("없는 사용자로 등록하면 USER_NOT_FOUND 이고 아무것도 저장하지 않는다")
    void 없는_사용자면_등록_실패() {
        when(userRepository.existsById(남)).thenReturn(false);

        assertThatThrownBy(() -> service.create(남,
                new TankCreateRequest("새 어항", null, null, null, null)))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.USER_NOT_FOUND);

        verify(tankRepository, never()).save(any());
        verify(tankMemberRepository, never()).save(any());
    }

    // ── 조회 ─────────────────────────────────────────────────────────────

    @Test
    @DisplayName("구성원이 아니면 어항을 조회할 수 없다")
    void 남의_어항은_조회_불가() {
        when(tankRepository.findById(어항ID)).thenReturn(Optional.of(어항(어항ID, 나)));
        when(tankMemberRepository.existsByTankIdAndUserId(어항ID, 남)).thenReturn(false);

        assertThatThrownBy(() -> service.getTank(어항ID, 남))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.TANK_FORBIDDEN);
    }

    @Test
    @DisplayName("없는 어항을 조회하면 TANK_NOT_FOUND")
    void 없는_어항_조회() {
        when(tankRepository.findById(어항ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getTank(어항ID, 나))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.TANK_NOT_FOUND);
    }

    @Test
    @DisplayName("소속된 어항이 없으면 빈 목록을 주고 어항 조회를 시도하지 않는다")
    void 소속_어항이_없으면_빈_목록() {
        when(tankMemberRepository.findByUserId(남)).thenReturn(List.of());

        assertThat(service.getMyTanks(남)).isEmpty();

        // 빈 목록으로 IN 절을 만들지 않는다.
        verify(tankRepository, never()).findByTankIdInOrderByCreatedAtDesc(any());
    }

    // ── 수정 ─────────────────────────────────────────────────────────────

    @Test
    @DisplayName("수정은 보낸 항목만 바꾸고 나머지는 그대로 둔다")
    void 수정은_보낸_것만_반영() {
        Tank tank = 어항(어항ID, 나);
        when(tankRepository.findById(어항ID)).thenReturn(Optional.of(tank));
        when(tankMemberRepository.existsByTankIdAndUserId(어항ID, 나)).thenReturn(true);

        // 이름만 보낸다
        service.update(어항ID, 나, new TankUpdateRequest("바뀐 이름", null, null, null, null));

        assertThat(tank.getName()).isEqualTo("바뀐 이름");
        assertThat(tank.getVolumeLiter()).isEqualTo(100);            // 안 보냈으니 유지
        assertThat(tank.getTankSize()).isEqualTo(TankSize.CUBE_45);  // 안 보냈으니 유지
    }

    @Test
    @DisplayName("수정은 소유자를 바꾸지 못한다")
    void 수정해도_소유자는_그대로() {
        Tank tank = 어항(어항ID, 나);
        when(tankRepository.findById(어항ID)).thenReturn(Optional.of(tank));
        when(tankMemberRepository.existsByTankIdAndUserId(어항ID, 나)).thenReturn(true);

        service.update(어항ID, 나, new TankUpdateRequest("바뀐 이름", null, null, null, null));

        assertThat(tank.getOwnerId()).isEqualTo(나);
    }

    // ── 삭제 ─────────────────────────────────────────────────────────────

    @Test
    @DisplayName("삭제하면 구성원 행을 먼저 지운다")
    void 삭제하면_구성원도_지운다() {
        when(tankRepository.findById(어항ID)).thenReturn(Optional.of(어항(어항ID, 나)));
        when(tankMemberRepository.existsByTankIdAndUserId(어항ID, 나)).thenReturn(true);

        service.delete(어항ID, 나);

        verify(tankMemberRepository).deleteByTankId(어항ID);
        verify(tankRepository).delete(any(Tank.class));
    }

    @Test
    @DisplayName("연결된 데이터가 남아 있으면 409 TANK_HAS_DEPENDENTS 로 거부한다")
    void 연결_데이터가_있으면_삭제_거부() {
        when(tankRepository.findById(어항ID)).thenReturn(Optional.of(어항(어항ID, 나)));
        when(tankMemberRepository.existsByTankIdAndUserId(어항ID, 나)).thenReturn(true);
        doThrow(new DataIntegrityViolationException("FK 위반"))
                .when(tankRepository).flush();

        assertThatThrownBy(() -> service.delete(어항ID, 나))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.TANK_HAS_DEPENDENTS);
    }

    @Test
    @DisplayName("남의 어항은 삭제할 수 없고 구성원 행도 건드리지 않는다")
    void 남의_어항은_삭제_불가() {
        when(tankRepository.findById(어항ID)).thenReturn(Optional.of(어항(어항ID, 나)));
        when(tankMemberRepository.existsByTankIdAndUserId(어항ID, 남)).thenReturn(false);

        assertThatThrownBy(() -> service.delete(어항ID, 남))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.TANK_FORBIDDEN);

        verify(tankMemberRepository, never()).deleteByTankId(anyLong());
        verify(tankRepository, never()).delete(any());
    }
}
