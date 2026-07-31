package com.smartfishtank.notification.service;

import com.smartfishtank.notification.entity.Platform;
import com.smartfishtank.notification.entity.PushToken;
import com.smartfishtank.notification.repository.PushTokenRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * PushTokenService 단위 테스트. 리포지토리를 mock 으로 대체해 DB 없이 분기만 검증한다.
 */
class PushTokenServiceTest {

    private static final Long 유저A = 1L;
    private static final Long 유저B = 2L;
    private static final String 토큰 = "fcm-token-AAA";

    private PushTokenRepository repository;
    private PushTokenService service;

    @BeforeEach
    void setUp() {
        repository = mock(PushTokenRepository.class);
        service = new PushTokenService(repository);
    }

    @Test
    void 처음_보는_토큰이면_새로_저장한다() {
        when(repository.findByFcmToken(토큰)).thenReturn(Optional.empty());

        service.register(유저A, 토큰, Platform.ANDROID);

        verify(repository).save(any(PushToken.class));
    }

    @Test
    void 이미_있는_토큰이면_저장하지_않고_갱신한다() {
        PushToken existing = PushToken.of(유저A, 토큰, Platform.ANDROID);
        when(repository.findByFcmToken(토큰)).thenReturn(Optional.of(existing));

        service.register(유저B, 토큰, Platform.ANDROID);

        // uq_fcm_token 때문에 또 save 하면 제약 위반이다. 재등록은 정상 흐름이므로 갱신해야 한다.
        verify(repository, never()).save(any());
        assertThat(existing.getUserId()).isEqualTo(유저B);
    }

    @Test
    void 같은_기기를_다른_계정이_쓰면_주인이_바뀐다() {
        PushToken existing = PushToken.of(유저A, 토큰, Platform.ANDROID);
        when(repository.findByFcmToken(토큰)).thenReturn(Optional.of(existing));

        service.register(유저B, 토큰, Platform.ANDROID);

        // 안 바꾸면 이전 사용자에게 알림이 계속 간다.
        assertThat(existing.getUserId()).isEqualTo(유저B);
    }

    @Test
    void 해제는_본인_토큰으로_한정된다() {
        service.unregister(유저A, 토큰);

        verify(repository).deleteByFcmTokenAndUserId(토큰, 유저A);
    }

    @Test
    void 없는_토큰을_해제해도_예외가_없다() {
        when(repository.deleteByFcmTokenAndUserId(토큰, 유저A)).thenReturn(0L);

        // 삭제는 멱등이어야 한다 — 로그아웃을 두 번 눌러도 에러가 나면 안 된다.
        assertThatCode(() -> service.unregister(유저A, 토큰)).doesNotThrowAnyException();
    }

    @Test
    @Timeout(5)
    void 만료_토큰_목록이_비면_DB를_건드리지_않는다() {
        service.removeDeadTokens(List.of());

        // 발송이 전부 성공한 흔한 경우다. 빈 IN 절로 쿼리를 날릴 이유가 없다.
        verify(repository, never()).deleteByFcmTokenIn(anyList());
    }

    @Test
    void 만료_토큰이_있으면_한꺼번에_지운다() {
        List<String> dead = List.of("dead-1", "dead-2");
        when(repository.deleteByFcmTokenIn(dead)).thenReturn(2L);

        service.removeDeadTokens(dead);

        verify(repository).deleteByFcmTokenIn(dead);
    }
}
