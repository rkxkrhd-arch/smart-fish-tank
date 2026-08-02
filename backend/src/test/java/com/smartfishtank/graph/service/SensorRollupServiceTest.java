package com.smartfishtank.graph.service;

import com.smartfishtank.graph.repository.SensorRollupRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 롤업 집계 구간 계산.
 *
 * <p>시각을 인자로 받게 만들어 둔 덕에 시계를 목킹하지 않고 순수하게 검증한다.
 * 컨테이너도 스프링 컨텍스트도 뜨지 않는다.
 *
 * <p>여기서 지키는 문장은 <b>"진행 중인 버킷을 저장하지 않는다"</b> 이다.
 * 상한을 {@code now} 로 잡으면 아직 5초 데이터가 들어오는 중인 현재 시각 버킷을
 * 절반만 집계해 저장하게 되고, 그 버킷을 조회하면 실제보다 표본이 적은 평균이 나온다.
 */
class SensorRollupServiceTest {

    private SensorRollupRepository repository;
    private SensorRollupService service;

    @BeforeEach
    void setUp() {
        repository = Mockito.mock(SensorRollupRepository.class);
        service = new SensorRollupService(repository);
        ReflectionTestUtils.setField(service, "pruningMarginDays", 1L);
    }

    @Test
    @DisplayName("진행 중인 버킷은 저장하지 않는다 — 상한이 현재 시각 버킷의 시작이다")
    void currentBucketIsExcluded() {
        LocalDateTime 지금 = LocalDateTime.parse("2026-08-02T11:37:22");

        service.rollUpClosedHours(지금, Duration.ofHours(3));

        ArgumentCaptor<LocalDateTime> from = ArgumentCaptor.forClass(LocalDateTime.class);
        ArgumentCaptor<LocalDateTime> to = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(repository).upsertHourlyBuckets(from.capture(), to.capture(), any());

        assertThat(to.getValue())
                .as("11:37 이 아니라 11:00 이어야 한다 — 11시 버킷은 아직 안 끝났다")
                .isEqualTo(LocalDateTime.parse("2026-08-02T11:00"));
        assertThat(from.getValue()).isEqualTo(LocalDateTime.parse("2026-08-02T08:00"));
    }

    @Test
    @DisplayName("프루닝 하한은 from 보다 여유폭만큼 이르다 — HW 가 시계를 고쳐도 경계 행이 안 사라진다")
    void pruningBoundHasMargin() {
        LocalDateTime 지금 = LocalDateTime.parse("2026-08-02T11:00");

        service.rollUpClosedHours(지금, Duration.ofHours(1));

        ArgumentCaptor<LocalDateTime> pruned = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(repository).upsertHourlyBuckets(any(), any(), pruned.capture());

        // 지금은 measured_at > received_at 이지만 시계가 고쳐지면 부등호가 뒤집힌다.
        // MQTT QoS 1 재전송으로 지연이 분~시간이 될 수 있어 초 단위 여유로는 부족하다.
        assertThat(pruned.getValue()).isEqualTo(LocalDateTime.parse("2026-08-01T10:00"));
    }

    @Test
    @DisplayName("닫힌 버킷이 하나도 없으면 쿼리를 보내지 않는다")
    void noClosedBucketMeansNoQuery() {
        LocalDateTime 지금 = LocalDateTime.parse("2026-08-02T11:37");

        int 결과 = service.rollUpClosedHours(지금, Duration.ZERO);

        assertThat(결과).isZero();
        verify(repository, never()).upsertHourlyBuckets(any(), any(), any());
    }

    @Test
    @DisplayName("원본이 비어 있으면 재집계를 건너뛴다 — 지금 DB 가 실제로 그 상태다")
    void emptySourceSkipsRebuild() {
        // 마지막 센서 수신이 2026-07-31 16:11 이후 없다. pH·암모니아·염분은 아예 0건이다.
        when(repository.findOldestReceivedAt()).thenReturn(null);

        int 결과 = service.rebuildAllFromRaw(LocalDateTime.parse("2026-08-02T11:00"));

        assertThat(결과).isZero();
        verify(repository, never()).upsertHourlyBuckets(any(), any(), any());
    }

    @Test
    @DisplayName("재집계는 가장 오래된 행이 속한 버킷부터 덮는다 — 앞부분만 집계된 채로 남지 않는다")
    void rebuildStartsAtOldestBucket() {
        when(repository.findOldestReceivedAt())
                .thenReturn(LocalDateTime.parse("2026-07-31T07:11:58.806"));

        service.rebuildAllFromRaw(LocalDateTime.parse("2026-08-02T11:37"));

        ArgumentCaptor<LocalDateTime> from = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(repository).upsertHourlyBuckets(from.capture(), any(), any());

        assertThat(from.getValue())
                .as("07:11:58 이 아니라 그 행이 속한 07:00 버킷부터여야 한다")
                .isEqualTo(LocalDateTime.parse("2026-07-31T07:00"));
    }
}
