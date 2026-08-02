package com.smartfishtank.notification.repository;

import jakarta.persistence.EntityManager;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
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
 * {@code -190} 발송 필터 SQL 검증. <b>이 테스트가 이 티켓에서 가장 값이 높다.</b>
 *
 * <p>거르는 조건이 SQL 안에 있어서 자바 단위 테스트로는 절대 확인되지 않는다.
 * 그리고 틀렸을 때의 증상이 <b>"왜인지 알림이 안 온다"</b> 하나뿐이다 — 예외도 경고도 나지 않고
 * 발송 건수만 조용히 줄어든다. 그래서 실제 MySQL 로 확인한다.
 * (H2 로 바꾸면 {@code BOOLEAN} · {@code CASE} · ENUM 동작이 달라 검증이 무의미해진다)
 *
 * <p>{@code ddl-auto=validate} 라 {@code user_notification_setting} 매핑이 한 칸만 어긋나도
 * 여기서 컨텍스트가 안 뜬다. {@code PushTokenRepositoryTest} 와 같은 관용구다.
 */
@DataJpaTest(properties = {
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.flyway.enabled=true"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers
class UserNotificationSettingRepositoryTest {

    @Container
    @ServiceConnection
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0");

    @Autowired
    private PushTokenRepository pushTokenRepository;

    @Autowired
    private EntityManager em;

    private long tankId;

    @BeforeEach
    void setUp() {
        // 어항 하나에 구성원 셋을 붙인다. 셋의 차이는 알림 설정뿐이다.
        long owner = insertUser("owner");
        tankId = insertTank(owner);
    }

    // =================================================================
    // 🔴 fail-open — 설정 행이 없는 사용자
    // =================================================================

    /**
     * 온보딩 이전에 가입한 사용자에게는 설정 행이 없다. 그 사람들이 알림을 잃으면 안 된다.
     *
     * <p>{@code LEFT JOIN} 이라 행이 없으면 {@code s.*} 가 전부 {@code NULL} 이 되고
     * {@code NULL = TRUE} 는 참이 아니다. 쿼리의 {@code s.user_id IS NULL} 가드가
     * 없으면 <b>정확히 반대로</b> 동작한다 — 이 테스트가 그 가드를 지킨다.
     */
    @Test
    @DisplayName("설정 행이 없는 사용자는 발송 대상에 포함된다")
    void missingSettingRowMeansEnabled() {
        long user = joinTank("nosetting");
        insertToken(user, "token-nosetting");
        // 설정 행을 일부러 만들지 않는다.

        assertThat(대상토큰("TEMPERATURE")).containsExactly("token-nosetting");
    }

    // =================================================================
    // 토글이 실제로 거른다
    // =================================================================

    @Test
    @DisplayName("토글을 끈 사용자의 토큰은 빠진다")
    void disabledToggleExcludesToken() {
        long on = joinTank("on");
        long off = joinTank("off");
        insertToken(on, "token-on");
        insertToken(off, "token-off");
        insertSetting(on, "temperature", true);
        insertSetting(off, "temperature", false);

        assertThat(대상토큰("TEMPERATURE")).containsExactly("token-on");
    }

    /**
     * 한 종류를 껐다고 다른 종류까지 막히면 안 된다.
     *
     * <p>{@code CASE} 가 엉뚱한 컬럼을 보면 이런 식으로 틀린다. 컬럼 이름이 7개라
     * 한 줄만 잘못 적어도 통과하는 조합이 많아서, 켠 것과 끈 것을 함께 확인한다.
     */
    @Test
    @DisplayName("끈 종류만 막히고 켠 종류는 그대로 간다")
    void togglesAreIndependent() {
        long user = joinTank("mixed");
        insertToken(user, "token-mixed");
        insertSetting(user, "temperature", false);   // 수온만 끄고 나머지는 기본값 TRUE

        assertThat(대상토큰("TEMPERATURE")).isEmpty();
        assertThat(대상토큰("PH")).containsExactly("token-mixed");
        assertThat(대상토큰("AMMONIA")).containsExactly("token-mixed");
        assertThat(대상토큰("SALINITY")).containsExactly("token-mixed");
        assertThat(대상토큰("FEEDING")).containsExactly("token-mixed");
        assertThat(대상토큰("BEHAVIOR")).containsExactly("token-mixed");
        assertThat(대상토큰("WATER_LEVEL")).containsExactly("token-mixed");
    }

    /**
     * {@code lowWaterRefill} 컬럼이 {@code WATER_LEVEL} 로 조회된다.
     *
     * <p>일곱 개 중 <b>이름이 다른 유일한 짝</b>이라 {@code CASE} 에서 가장 틀리기 쉽다.
     * 나머지 여섯은 API 키와 {@code PushType} 이름이 같아서 오타가 나면 눈에 띈다.
     */
    @Test
    @DisplayName("lowWaterRefill 컬럼이 WATER_LEVEL 토글이다")
    void lowWaterRefillMapsToWaterLevel() {
        long user = joinTank("water");
        insertToken(user, "token-water");
        insertSetting(user, "low_water_refill", false);

        assertThat(대상토큰("WATER_LEVEL")).isEmpty();
        assertThat(대상토큰("TEMPERATURE")).containsExactly("token-water");
    }

    @Test
    @DisplayName("한 사람이 기기를 여러 대 써도 전부 걸러진다")
    void allTokensOfOneUserAreFiltered() {
        long user = joinTank("multi");
        insertToken(user, "token-phone");
        insertToken(user, "token-tablet");
        insertSetting(user, "ammonia", false);

        assertThat(대상토큰("AMMONIA")).isEmpty();
        assertThat(대상토큰("PH")).containsExactlyInAnyOrder("token-phone", "token-tablet");
    }

    /**
     * 다른 어항 구성원은 애초에 대상이 아니다 — 설정과 무관하다.
     *
     * <p>필터를 넣다가 {@code tank_id} 조건이 헐거워지면 <b>남의 어항 알림이 간다.</b>
     * 조인이 세 테이블로 늘어난 뒤라 확인해 둘 값어치가 있다.
     */
    @Test
    @DisplayName("다른 어항 구성원에게는 가지 않는다")
    void otherTankMembersAreNotTargeted() {
        long mine = joinTank("mine");
        insertToken(mine, "token-mine");

        long otherOwner = insertUser("other-owner");
        long otherTank = insertTank(otherOwner);
        long stranger = insertUser("stranger");
        insertMember(otherTank, stranger);
        insertToken(stranger, "token-stranger");

        assertThat(대상토큰("TEMPERATURE")).containsExactly("token-mine");
    }

    // ---------- 픽스처 ----------

    private List<String> 대상토큰(String pushType) {
        em.flush();
        em.clear();
        return pushTokenRepository.findFcmTokensByTankIdAndPushType(tankId, pushType);
    }

    /** 어항 구성원인 사용자 하나. */
    private long joinTank(String tag) {
        long userId = insertUser(tag);
        insertMember(tankId, userId);
        return userId;
    }

    private long insertUser(String tag) {
        // email 이 UNIQUE 라 태그로 가른다. password_hash·nickname 도 NOT NULL 이다.
        em.createNativeQuery("""
                INSERT INTO `user` (email, password_hash, nickname, status, created_at, updated_at)
                VALUES (?1, 'N/A', ?2, 'ACTIVE', NOW(3), NOW(3))
                """).setParameter(1, tag + "@test.local").setParameter(2, tag).executeUpdate();
        return ((Number) em.createNativeQuery("SELECT LAST_INSERT_ID()").getSingleResult()).longValue();
    }

    private long insertTank(long ownerId) {
        em.createNativeQuery("""
                INSERT INTO tank (owner_id, name, created_at, updated_at)
                VALUES (?1, '테스트 어항', NOW(3), NOW(3))
                """).setParameter(1, ownerId).executeUpdate();
        return ((Number) em.createNativeQuery("SELECT LAST_INSERT_ID()").getSingleResult()).longValue();
    }

    private void insertMember(long tankId, long userId) {
        em.createNativeQuery("""
                INSERT INTO tank_member (tank_id, user_id, created_at) VALUES (?1, ?2, NOW(3))
                """).setParameter(1, tankId).setParameter(2, userId).executeUpdate();
    }

    private void insertToken(long userId, String token) {
        em.createNativeQuery("""
                INSERT INTO push_token (user_id, fcm_token, platform, created_at, updated_at)
                VALUES (?1, ?2, 'ANDROID', NOW(3), NOW(3))
                """).setParameter(1, userId).setParameter(2, token).executeUpdate();
    }

    /**
     * 설정 행을 만들고 컬럼 하나만 바꾼다. 나머지는 DB 기본값 {@code TRUE} 다.
     *
     * <p>컬럼명을 문자열로 이어붙이지만 <b>테스트가 주는 상수뿐</b>이라 안전하다.
     * 운영 코드는 {@code CASE} 로 고르고 조립하지 않는다.
     */
    private void insertSetting(long userId, String column, boolean value) {
        em.createNativeQuery("""
                INSERT INTO user_notification_setting (user_id, created_at, updated_at)
                VALUES (?1, NOW(3), NOW(3))
                """).setParameter(1, userId).executeUpdate();
        em.createNativeQuery(
                        "UPDATE user_notification_setting SET " + column + " = ?1 WHERE user_id = ?2")
                .setParameter(1, value).setParameter(2, userId).executeUpdate();
    }
}
