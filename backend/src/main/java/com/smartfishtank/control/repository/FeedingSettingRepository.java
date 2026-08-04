package com.smartfishtank.control.repository;

import com.smartfishtank.control.dto.FeedingSettings;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Time;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.Optional;

/**
 * 급여 설정 저장·조회. {@code tank_setting} 의 세 컬럼
 * ({@code feed_time} · {@code feed_amount_g} · {@code auto_control_feed})만 본다.
 *
 * <h2>같은 테이블을 도메인별 저장소가 각자 본다</h2>
 *
 * <p>{@code tank_setting} 은 어항당 1행이지만 세 도메인이 각자의 컬럼만 쓴다.
 * <pre>
 * tanksetting/TankSettingRepository            auto_control_temperature · _ph_ammonia · _water_level
 * sensor/repository/TankBaselineRepository     baseline_salinity
 * control/repository/FeedingSettingRepository  feed_time · feed_amount_g · auto_control_feed  ← 이 클래스
 * </pre>
 * {@code TankSettingRepository.upsertAutoControl} 주석이 그 경계를 먼저 선언했다 —
 * <b>"다른 도메인의 값은 그대로 둔다."</b> 이 클래스도 같은 규율을 따른다.
 *
 * <p>🔴 <b>{@code auto_control_feed} 는 이름이 {@code auto_control_} 로 시작하지만
 * 이 클래스(급여 도메인)가 소유한다.</b> 접두사만 보고 {@code TankSettingRepository} 로
 * 옮기지 마라 — 옮기면 {@code AutoControlSettings} 에 급여가 끼어들고, 그 record 는
 * {@code control/config} MQTT payload 를 만드는 원본이다. 펌웨어는 그 메시지에서
 * <b>정확히 네 키</b>({@code temperature}·{@code ph}·{@code ammonia}·{@code waterLevel})를
 * 요구하고 모르는 키가 하나라도 있으면 <b>메시지 전체를 거부</b>한다
 * ({@code ControlConfigMessage} javadoc). 급여 예약은 별 토픽
 * ({@code config/feeder/schedules})이라 그 payload 에 실릴 값이 아니다.
 *
 * <p>이름을 {@code auto_control_feed} 로 맞춘 이유는 <b>읽는 쪽</b>에 있다
 * ({@code V20260805_252}) — 대시보드가 장치 네 칸을 "자동제어가 걸려 있나" 하나의
 * 기준으로 보여주는데, 세 칸은 {@code auto_control_*} 이고 급여기만
 * {@code feed_active} 였다. 같은 뜻의 값이 이름만 다르면 읽는 쪽에 매핑이 하나 더 생긴다.
 *
 * <p>엔티티로 합치지 않는 이유는 {@code TankSettingRepository} 클래스 주석에 있다 —
 * 이 프로젝트의 {@code tank}·{@code user}·{@code tank_setting} 계열은 전부
 * {@code JdbcTemplate} 네이티브 쿼리다. 섞으면 두 벌 매핑과 flush 순서 사고가 난다.
 */
@Repository
@RequiredArgsConstructor
public class FeedingSettingRepository {

    private final JdbcTemplate jdbc;

    /**
     * 급여 설정. <b>행이 없으면 {@link Optional#empty()}</b> 다.
     *
     * <p>{@code tank_setting} 행 자체가 없을 수 있다 — 온보딩에서 염도를 넣은 어항에만 생긴다.
     * 호출자가 {@link FeedingSettings#none()} 으로 대체한다.
     */
    public Optional<FeedingSettings> find(long tankId) {
        return jdbc.query("""
                                SELECT feed_time, feed_amount_g, auto_control_feed
                                  FROM tank_setting
                                 WHERE tank_id = ?
                                """,
                        (rs, rowNum) -> {
                            Time t = rs.getTime("feed_time");
                            return new FeedingSettings(
                                    t == null ? null : t.toLocalTime(),
                                    rs.getBigDecimal("feed_amount_g"),
                                    rs.getBoolean("auto_control_feed"));
                        },
                        tankId)
                .stream()
                .findFirst();
    }

    /**
     * 급여 설정을 저장한다. 행이 없으면 만든다.
     *
     * <p>{@code INSERT ... ON DUPLICATE KEY UPDATE} 한 문장이다. 조회 후 분기하면
     * 두 요청이 동시에 들어올 때 둘 다 INSERT 를 시도해 하나가 깨진다.
     *
     * <p><b>급여 세 컬럼과 {@code updated_at} 만 건드린다.</b>
     * 나머지 {@code auto_control_*}({@code temperature}·{@code ph_ammonia}·{@code water_level})와
     * {@code baseline_salinity} 는 새 행에서 각자의 기본값으로 남고 기존 행이면 손대지 않는다.
     *
     * <p>{@code feedTime} 은 {@link Time#valueOf(java.time.LocalTime)} 로 넘긴다 —
     * {@code LocalTime} 을 그대로 주면 드라이버가 타입을 못 정한다.
     */
    public void upsert(long tankId, FeedingSettings settings, LocalDateTime now) {
        jdbc.update("""
                        INSERT INTO tank_setting (tank_id, feed_time, feed_amount_g,
                                                  auto_control_feed, updated_at)
                        VALUES (?, ?, ?, ?, ?)
                        ON DUPLICATE KEY UPDATE
                            feed_time         = VALUES(feed_time),
                            feed_amount_g     = VALUES(feed_amount_g),
                            auto_control_feed = VALUES(auto_control_feed),
                            updated_at        = VALUES(updated_at)
                        """,
                tankId,
                settings.feedTime() == null ? null : Time.valueOf(settings.feedTime()),
                settings.amountG(),
                settings.active(),
                Timestamp.valueOf(now));
    }
}
