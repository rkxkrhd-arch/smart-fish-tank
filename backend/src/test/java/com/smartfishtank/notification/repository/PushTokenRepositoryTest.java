package com.smartfishtank.notification.repository;

import com.smartfishtank.notification.entity.Platform;
import com.smartfishtank.notification.entity.PushToken;
import com.smartfishtank.notification.repository.PushTokenRepository;
import jakarta.persistence.EntityManager;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * push_token 매핑·리포지토리 검증.
 *
 * <p><b>이 테스트의 첫 번째 목적은 컨텍스트가 뜨는 것 자체다.</b> Flyway 가 V1__init.sql 로
 * 실제 스키마를 만들고 {@code ddl-auto: validate} 가 엔티티와 대조하므로, 컬럼명·타입이
 * 하나라도 어긋나면 여기서 부팅이 실패한다. 운영에서 터질 일을 테스트로 앞당긴다.
 *
 * <p>특히 {@code platform} 은 MySQL ENUM 이라 매핑이 미묘하다 — 로컬 H2 로는 검증되지 않는다.
 */
@DataJpaTest(properties = {
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.flyway.enabled=true"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers
class PushTokenRepositoryTest {

    @Container
    @ServiceConnection
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0");

    @Autowired
    private PushTokenRepository repository;

    @Autowired
    private EntityManager em;

    private Long 유저A;
    private Long 유저B;

    @BeforeEach
    void setUp() {
        유저A = 사용자만들기("a@e205.com", "아무개");
        유저B = 사용자만들기("b@e205.com", "다른이");
    }

    @Test
    void 토큰을_등록하고_조회한다() {
        repository.save(PushToken.of(유저A, "token-A", Platform.ANDROID));
        em.flush();
        em.clear();

        Optional<PushToken> found = repository.findByFcmToken("token-A");

        assertThat(found).isPresent();
        assertThat(found.get().getUserId()).isEqualTo(유저A);
        assertThat(found.get().getPlatform()).isEqualTo(Platform.ANDROID);
        // NOT NULL 인데 DB 기본값이 없다 — @PrePersist 가 채우지 않으면 여기서 터진다.
        assertThat(found.get().getCreatedAt()).isNotNull();
        assertThat(found.get().getUpdatedAt()).isNotNull();
    }

    @Test
    void 같은_기기를_다른_계정이_쓰면_주인이_바뀐다() {
        repository.save(PushToken.of(유저A, "token-공용기기", Platform.ANDROID));
        em.flush();
        em.clear();

        // 로그아웃 후 다른 계정 로그인 — FCM 토큰은 그대로다.
        PushToken existing = repository.findByFcmToken("token-공용기기").orElseThrow();
        existing.reassign(유저B, Platform.ANDROID);
        em.flush();
        em.clear();

        assertThat(repository.findByFcmToken("token-공용기기").orElseThrow().getUserId())
                .isEqualTo(유저B);
        // 갱신이지 추가가 아니다 — uq_fcm_token 이 있으니 행은 하나뿐이어야 한다.
        assertThat(repository.count()).isEqualTo(1);
    }

    @Test
    void 본인_토큰만_해제된다() {
        repository.save(PushToken.of(유저A, "token-A", Platform.ANDROID));
        em.flush();
        em.clear();

        long 남의것삭제 = repository.deleteByFcmTokenAndUserId("token-A", 유저B);
        assertThat(남의것삭제).isZero();
        assertThat(repository.count()).isEqualTo(1);

        long 본인것삭제 = repository.deleteByFcmTokenAndUserId("token-A", 유저A);
        assertThat(본인것삭제).isEqualTo(1);
    }

    @Test
    void 사용자별_토큰을_모아_조회한다() {
        repository.save(PushToken.of(유저A, "token-A1", Platform.ANDROID));
        repository.save(PushToken.of(유저A, "token-A2", Platform.ANDROID));   // 기기 2대
        repository.save(PushToken.of(유저B, "token-B1", Platform.ANDROID));
        em.flush();
        em.clear();

        List<PushToken> tokens = repository.findByUserIdIn(List.of(유저A, 유저B));

        assertThat(tokens).hasSize(3);
        assertThat(tokens).extracting(PushToken::getFcmToken)
                .containsExactlyInAnyOrder("token-A1", "token-A2", "token-B1");
    }

    @Test
    void 만료_토큰을_한꺼번에_지운다() {
        repository.save(PushToken.of(유저A, "token-dead1", Platform.ANDROID));
        repository.save(PushToken.of(유저A, "token-dead2", Platform.ANDROID));
        repository.save(PushToken.of(유저B, "token-live", Platform.ANDROID));
        em.flush();
        em.clear();

        // FcmSender.sendAll() 이 돌려준 목록을 그대로 넘기는 흐름이다.
        long deleted = repository.deleteByFcmTokenIn(List.of("token-dead1", "token-dead2"));

        assertThat(deleted).isEqualTo(2);
        assertThat(repository.findByFcmToken("token-live")).isPresent();
    }

    /** user 는 FK 대상이라 행이 먼저 있어야 한다. User 엔티티가 없으므로 네이티브로 넣는다. */
    private Long 사용자만들기(String email, String nickname) {
        em.createNativeQuery("""
                        INSERT INTO `user` (email, password_hash, nickname, status, created_at, updated_at)
                        VALUES (?, 'x', ?, 'ACTIVE', NOW(3), NOW(3))
                        """)
                .setParameter(1, email)
                .setParameter(2, nickname)
                .executeUpdate();
        return ((Number) em.createNativeQuery("SELECT LAST_INSERT_ID()").getSingleResult()).longValue();
    }
}
