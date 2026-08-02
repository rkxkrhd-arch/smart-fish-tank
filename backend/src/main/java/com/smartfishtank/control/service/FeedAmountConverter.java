package com.smartfishtank.control.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Optional;

/**
 * 급여량(그램) ↔ 모터 회전 시간(초) 변환. <b>그램 기준값이 사는 유일한 곳</b>이다.
 *
 * <pre>
 * 사용자 요청  →  amountG (그램)
 *              ÷  actuator.feed_g_per_sec   (백엔드가 실측·소유)
 *              =  durationSec               (급여기는 받은 초만큼만 돈다)
 * </pre>
 *
 * <p>⚠️ <b>양쪽이 모두 보정하면 사료가 몇 배로 나간다.</b> 환산은 백엔드 단독 책임이다
 * ({@code docs/api-spec/mqtt-topic-contract.md:77-88}). 급여기는 자체 보정을 하지 않는다.
 *
 * <h2>🔴 기본 급여량 0.5g 에는 근거가 없다 — 임의값이다</h2>
 *
 * 관제탑 지정값(2026-08-01)이고, 아래는 그 판단의 배경으로 <b>실제 확인한 사실</b>이다.
 *
 * <ol>
 *   <li><b>도감에 급여량 컬럼이 아예 없다.</b> {@code marine_species}
 *       ({@code V1__init.sql:276-295})는 수온({@code temp_min}/{@code temp_max}) · pH · 염도 ·
 *       공격성({@code aggression}) · 식성({@code diet}) · 최소수조({@code min_tank_liter}) ·
 *       난이도({@code care_level})까지만 갖는다. <b>그램 정보는 어디에도 없다</b> —
 *       즉 어종에서 적정 급여량을 끌어올 방법이 없다.</li>
 *
 *   <li><b>{@code actuator.feed_g_per_sec} 은 값이 NULL 이다.</b> 컬럼 선언
 *       ({@code V1__init.sql:82})만 있고 실측 시드가 0건이다(V20260802_195 도 NULL 로 넣는다).
 *       그램을 초로 바꾸는 계수가 없으면 <b>어떤 그램 값도 명령으로 번역되지 않는다.</b></li>
 *
 *   <li>따라서 0.5 는 <b>자리를 채우는 임의값</b>이다. HW 실측이 오면 교체해야 한다.</li>
 *
 *   <li>참고로 흰동가리 한 마리 하루 급여량은 통상 <b>0.1g 안팎</b>이다.
 *       2g 같은 값을 쓰면 과급여로 암모니아가 올라가 알림 엔진 시연을 오염시킨다.</li>
 * </ol>
 *
 * <p>값을 바꿀 때는 {@code application.yml} 을 건드리지 않는다 — 그 파일은 S15P11E205-42 가
 * 100% 소유하고 4번째 줄에 "이 yml 자체는 편집하지 않는다" 고 적혀 있다.
 * 아래 {@code @Value} 의 콜론 뒤 기본값을 고치거나, 환경변수
 * {@code FEEDER_DEFAULT_AMOUNT_G} 로 덮어쓴다(Spring relaxed binding).
 */
@Service
public class FeedAmountConverter {

    /** 나눗셈 결과의 소수 자리수. 초 단위라 0.01초(10ms)면 충분하다. */
    private static final int DURATION_SCALE = 2;

    private final BigDecimal defaultAmountG;

    public FeedAmountConverter(@Value("${feeder.default-amount-g:0.5}") BigDecimal defaultAmountG) {
        this.defaultAmountG = defaultAmountG;
    }

    /** 요청에 급여량이 없을 때 쓰는 기본값. 근거는 클래스 주석 참고 — <b>임의값이다.</b> */
    public BigDecimal defaultAmountG() {
        return defaultAmountG;
    }

    /**
     * 그램을 모터 회전 초로 바꾼다.
     *
     * <p><b>{@code Optional} 인 이유</b> — 계수가 없는 것은 오류가 아니라 <b>정상적인 미완성 상태</b>다
     * (HW 실측 대기 중). 예외를 던지면 정상 상황에 예외를 쓰는 셈이고, {@code null} 을 돌려주면
     * 호출부가 검사를 잊었을 때 NPE 로 터진다. {@code Optional} 은 컴파일러가
     * "비어 있을 수 있다" 를 호출부에 강제로 알려준다.
     *
     * @param amountG     급여량(그램). {@code null} 이거나 0 이하면 비어 있는 값
     * @param feedGPerSec 1초당 나오는 그램 수. <b>현재 항상 {@code null} 이다</b>
     * @return 회전 시간(초). 계수가 없거나 0 이하면 {@code Optional.empty()}
     */
    public Optional<BigDecimal> toDurationSec(BigDecimal amountG, BigDecimal feedGPerSec) {
        if (amountG == null || amountG.compareTo(BigDecimal.ZERO) <= 0) {
            return Optional.empty();
        }
        // 0 으로 나누면 ArithmeticException 이다. 음수 계수도 물리적으로 말이 안 된다.
        if (feedGPerSec == null || feedGPerSec.compareTo(BigDecimal.ZERO) <= 0) {
            return Optional.empty();
        }
        // 자리수와 반올림을 반드시 명시한다. divide(b) 만 쓰면 나누어떨어지지 않을 때
        // ArithmeticException: Non-terminating decimal expansion 이 난다.
        return Optional.of(amountG.divide(feedGPerSec, DURATION_SCALE, RoundingMode.HALF_UP));
    }
}
