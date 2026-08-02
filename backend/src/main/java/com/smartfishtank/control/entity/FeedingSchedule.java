package com.smartfishtank.control.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.LocalTime;

import static lombok.AccessLevel.PROTECTED;

/**
 * {@code feeding_schedule} 한 행 — 매일 반복되는 급여 예약.
 *
 * <pre>
 * schedule_id BIGINT AUTO_INCREMENT
 * tank_id     BIGINT       NOT NULL   -- fk_feed_tank
 * feed_time   TIME         NOT NULL   -- 날짜가 없다. 매일 반복되는 벽시계 시각이다
 * amount_g    DECIMAL(6,2) NOT NULL
 * active      BOOLEAN      NOT NULL DEFAULT TRUE
 * created_by  BIGINT                  -- fk_feed_user. nullable
 * created_at  DATETIME(3)  NOT NULL
 * updated_at  DATETIME(3)  NOT NULL
 * </pre>
 *
 * <p>{@code feed_time} 이 {@link LocalTime}({@code LocalDateTime} 이 아니다)인 것이 이 테이블의
 * 성격을 그대로 말한다 — <b>"매일 09:00"</b> 이지 특정 날짜의 한 시점이 아니다.
 *
 * <p>⚠️ 이 시각은 <b>한국 시간 벽시계</b>다. 급여기에 내려보낼 때도 {@code "09:00"} 문자열로
 * 보낸다. epoch 나 UTC 로 보내지 않는 이유는 기기 시계가 어긋나도 벽시계 비교라면
 * 기기의 로컬 시각 표시만 맞으면 동작하기 때문이다.
 */
@Entity
@Table(name = "feeding_schedule")
@Getter
@NoArgsConstructor(access = PROTECTED)
@AllArgsConstructor
public class FeedingSchedule {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "schedule_id")
    private Long scheduleId;

    @Column(name = "tank_id")
    private Long tankId;

    @Column(name = "feed_time")
    private LocalTime feedTime;

    @Column(name = "amount_g")
    private BigDecimal amountG;

    @Column(name = "active")
    private Boolean active;

    @Column(name = "created_by")
    private Long createdBy;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    public static FeedingSchedule create(Long tankId, LocalTime feedTime, BigDecimal amountG,
                                         Boolean active, Long createdBy, LocalDateTime now) {
        return new FeedingSchedule(null, tankId, feedTime, amountG,
                active == null || active, createdBy, now, now);
    }

    /**
     * 부분 수정. {@code null} 인 인자는 "바꾸지 않는다" 는 뜻이다.
     *
     * <p>PATCH 는 "보내지 않은 필드는 그대로" 가 규약이라 {@code null} 을 "비우기" 로 해석하면 안 된다.
     * 세 필드 모두 DB 가 {@code NOT NULL} 이라 애초에 비울 수도 없다.
     */
    public void update(LocalTime feedTime, BigDecimal amountG, Boolean active, LocalDateTime now) {
        if (feedTime != null) {
            this.feedTime = feedTime;
        }
        if (amountG != null) {
            this.amountG = amountG;
        }
        if (active != null) {
            this.active = active;
        }
        this.updatedAt = now;
    }
}
