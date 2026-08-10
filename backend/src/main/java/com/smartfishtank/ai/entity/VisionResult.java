package com.smartfishtank.ai.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

import static lombok.AccessLevel.PROTECTED;

/**
 * {@code vision_result} 한 행 — Jetson 비전 분석 결과.
 *
 * <pre>
 * vision_id         BIGINT AUTO_INCREMENT
 * tank_id           BIGINT       NOT NULL   -- fk_vision_tank → tank(tank_id)
 * activity_level    INT
 * object_count      INT                     -- AI 가 보내지 않는다. 항상 NULL
 * abnormal_behavior VARCHAR(16)             -- V20260806_259 에서 복구
 * model             VARCHAR(50)
 * detected_at       DATETIME(3)  NOT NULL
 * created_at        DATETIME(3)  NOT NULL
 * UNIQUE uq_vision (tank_id, detected_at)   -- V20260730_1 에서 추가
 * </pre>
 *
 * <h2>🔴 {@code abnormal_behavior} 는 되살렸고 {@code behavior_note} 는 아니다</h2>
 *
 * 둘 다 V20260730_1({@code S15P11E205-107})에서 DROP 됐지만 사정이 달랐다.
 *
 * <pre>
 * abnormal_behavior  AI 가 계속 발행했다. 판단 기준이 없어서 지웠다  → V20260806_259 복구
 * behavior_note      AI 가 발행한 적이 없다. 영원히 NULL 이었다      → 되살리지 않는다
 * </pre>
 *
 * <p>복구된 컬럼은 <b>타입이 다르다.</b> 옛 컬럼은 {@code BOOLEAN} 이었고 지금은
 * {@code VARCHAR(16)} 에 {@code LOW}·{@code NORMAL}·{@code HIGH} 가 들어간다
 * ({@link BehaviorLevel}). 되돌린 것이 아니라 새 계약으로 다시 만든 것이다.
 *
 * <p>{@code object_count} 는 매핑만 해 두고 항상 {@code null} 로 저장한다. AI 가 개체 수를 보내기
 * 시작하면 매퍼 한 줄만 고치면 되고, 컬럼은 이미 V1 부터 있어 마이그레이션이 필요 없다.
 *
 * <p>🚫 {@code detected_at} 은 <b>DATETIME(3) 이라 타임존을 담지 못한다.</b> UTC 로 변환해서 넣는다
 * ({@code VisionMapper} 담당). {@code created_at} 도 같은 기준(UTC)이어야 두 값의 비교가 성립한다.
 */
@Entity
@Table(name = "vision_result")
@Getter
@NoArgsConstructor(access = PROTECTED)
@AllArgsConstructor
public class VisionResult {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "vision_id")
    private Long visionId;

    @Column(name = "tank_id")
    private Long tankId;

    private Integer activityLevel;

    /** AI 가 보내지 않는다. 컬럼은 V1 부터 있으므로 자리만 잡아 둔다. */
    private Integer objectCount;

    /**
     * AI 파트의 행동 판정 <b>원문</b>. {@code LOW}·{@code NORMAL}·{@code HIGH}
     * ({@link BehaviorLevel}).
     *
     * <p>🔴 <b>{@code BehaviorLevel} 이 아니라 {@code String} 으로 들고 있다.</b> {@code @Enumerated}
     * 로 매핑하면 AI 가 값을 하나 늘렸을 때 <b>읽는 순간 {@code IllegalArgumentException}</b> 이 나
     * 그 어항의 조회가 통째로 멈춘다. 문자열로 두면 모르는 값도 그대로 담기고, 해석은
     * {@link BehaviorLevel#parse} 가 필요한 자리에서만 한다.
     *
     * <p>원문을 남기는 것 자체가 목적이기도 하다 — "AI 가 무엇을 보냈길래 알림이 안 갔나" 를
     * 나중에 되짚을 수 있는 유일한 근거다.
     *
     * <p>{@code null} 은 <b>모른다</b>다. 2026-08-03 이전 161행이 전부 여기 해당한다.
     * "이상 없음"({@code NORMAL})과 섞지 마라 — 섞으면 회복 알림이 잘못 나간다.
     */
    private String abnormalBehavior;

    private String model;

    /** 탐지 시각(UTC). 페이로드의 {@code detectedAt} 을 변환한 값이다. */
    private LocalDateTime detectedAt;

    /** 수신·저장 시각(UTC). {@code detectedAt} 과 기준이 같아야 age 계산이 성립한다. */
    private LocalDateTime createdAt;
}
