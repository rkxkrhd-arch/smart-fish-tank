package com.smartfishtank.ai.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartfishtank.ai.dto.HeartbeatPayload;
import com.smartfishtank.ai.repository.DeviceHeartbeatRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;

/**
 * {@code smartfishtank/e205/heartbeat} 한 건으로 {@code device.last_seen_at} 을 갱신한다.
 *
 * <p>호출자는 <b>Paho 수신 스레드</b>다. 예외를 밖으로 내보내면 연결이 끊기고 그 뒤로 아무
 * 메시지도 들어오지 않는다(Paho 의 문서화된 동작). 예상되는 실패는 여기서 삼킨다.
 *
 * <p><b>이력을 남기지 않는다.</b> 30초 주기면 하루 2,880행인데 "마지막으로 살아 있던 시각" 외에는
 * 쓸 데가 없다. 컬럼 하나를 덮어쓰는 것으로 충분하다.
 *
 * <p>🚫 이 클래스에 {@code @Transactional} 을 붙이지 마라. 트랜잭션 경계는 리포지토리 메서드에
 * 있다({@code DeviceHeartbeatRepository.updateLastSeenAt}). 바깥에 하나 더 만들면
 * rollback-only 전파 함정이 되살아난다({@code VisionService} 주석 참고).
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class HeartbeatService {

    private final ObjectMapper objectMapper;
    private final DeviceHeartbeatRepository deviceHeartbeatRepository;

    /**
     * @param json UTF-8 로 디코딩된 payload 원문
     */
    public void handle(String json) {

        HeartbeatPayload payload = parse(json);
        if (payload == null) {
            return;   // parse() 가 이미 원문을 로그에 남겼다
        }

        if (payload.tankId() == null || payload.deviceType() == null || payload.sentAt() == null) {
            log.warn("[heartbeat] 필수값 누락 — 메시지 폐기: tankId={} deviceType={} sentAt={}",
                    payload.tankId(), payload.deviceType(), payload.sentAt());
            return;
        }

        LocalDateTime sentAt;
        try {
            // Jetson 시각은 UTC + Z 로 정확하다(2026-07-30 실측) — 보정하지 않는다.
            // 그래도 OffsetDateTime 으로 파싱한다: LocalDateTime.parse 는 끝의 Z 에서 깨지고,
            // 나중에 +09:00 로 바뀌어도 이 코드가 조용히 9시간 틀리지 않는다.
            sentAt = OffsetDateTime.parse(payload.sentAt())
                    .withOffsetSameInstant(ZoneOffset.UTC)
                    .toLocalDateTime();
        } catch (DateTimeParseException e) {
            log.warn("[heartbeat] sentAt 파싱 실패 — 메시지 폐기: {}", payload.sentAt());
            return;
        }

        try {
            int updated = deviceHeartbeatRepository.updateLastSeenAt(
                    payload.tankId(), payload.deviceType(), sentAt);

            if (updated == 0) {
                logNoUpdate(payload, sentAt);
            }
        } catch (DataAccessException e) {
            // DB 가 잠깐 죽어도 30초 뒤 다음 heartbeat 가 온다. 여기서 던져 연결을 잃는 게 훨씬 비싸다.
            log.warn("[heartbeat] last_seen_at 갱신 실패 — 폐기: tankId={} deviceType={}",
                    payload.tankId(), payload.deviceType(), e);
        }
    }

    /**
     * 0행 갱신의 두 원인을 구분해서 남긴다.
     *
     * <p>구분하지 않으면 30초마다 같은 줄이 찍히는데 그게 정상인지 설정 오류인지 알 수 없다.
     * <ul>
     *   <li><b>행이 없다</b> — V20260730_1 의 JETSON 시드가 적용되지 않았거나 {@code deviceType} 문자열이
     *       DB ENUM 과 다르다(대소문자 포함). <b>고쳐야 할 문제</b>라 WARN 이다.
     *       이 상태에서는 heartbeat 가 아무 효과도 내지 못한다.</li>
     *   <li><b>이미 더 최신이다</b> — QoS 1 재전송으로 옛 메시지가 늦게 도착했다. 정상이라 DEBUG 다.</li>
     * </ul>
     */
    private void logNoUpdate(HeartbeatPayload payload, LocalDateTime sentAt) {
        boolean deviceExists = deviceHeartbeatRepository.exists(payload.tankId(), payload.deviceType());

        if (deviceExists) {
            log.debug("[heartbeat] 이미 더 최신이라 무시(재전송 추정): tankId={} deviceType={} sentAt={}",
                    payload.tankId(), payload.deviceType(), sentAt);
        } else {
            log.warn("[heartbeat] device 행이 없어 갱신되지 않았다 — V20260730_1 의 JETSON 시드와 deviceType 표기를 확인하라"
                            + ": tankId={} deviceType={}",
                    payload.tankId(), payload.deviceType());
        }
    }

    /**
     * JSON 파싱. <b>실패를 삼키고 {@code null} 을 돌려준다.</b> 이유는 {@code VisionService.parse} 와 같다 —
     * 던지면 Paho 콜백까지 올라가 연결이 끊긴다.
     */
    private HeartbeatPayload parse(String json) {
        try {
            return objectMapper.readValue(json, HeartbeatPayload.class);
        } catch (JsonProcessingException e) {
            log.warn("[heartbeat] 파싱 실패 — 메시지 폐기: {}", json, e);
            return null;
        }
    }
}
