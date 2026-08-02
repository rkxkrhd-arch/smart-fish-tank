package com.smartfishtank.control.controller;

import com.smartfishtank.common.response.ApiResponse;
import com.smartfishtank.control.dto.FeedingScheduleCreateRequest;
import com.smartfishtank.control.dto.FeedingScheduleResponse;
import com.smartfishtank.control.dto.FeedingScheduleUpdateRequest;
import com.smartfishtank.control.service.FeedingScheduleService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 급여 예약 CRUD — {@code endpoint-draft.md:90-93} 의 21~24번.
 *
 * <p>변경(POST·PATCH·DELETE)이 성공하면 서비스가 {@code config/feeder/schedules} 로
 * <b>전체 목록을 재발행</b>한다. 조회(GET)는 발행하지 않는다.
 */
@RestController
@RequestMapping("/api/v1/tanks/{tankId}/feeding-schedules")
@RequiredArgsConstructor
public class FeedingScheduleController {

    private final FeedingScheduleService feedingScheduleService;

    @GetMapping
    public ApiResponse<List<FeedingScheduleResponse>> list(@PathVariable Long tankId,
                                                           @RequestHeader("X-User-Id") Long userId) {
        return ApiResponse.ok(feedingScheduleService.list(tankId, userId));
    }

    @PostMapping
    public ApiResponse<FeedingScheduleResponse> create(
            @PathVariable Long tankId,
            @RequestHeader("X-User-Id") Long userId,
            @Valid @RequestBody FeedingScheduleCreateRequest request) {
        return ApiResponse.ok(feedingScheduleService.create(tankId, userId, request));
    }

    @PatchMapping("/{scheduleId}")
    public ApiResponse<FeedingScheduleResponse> update(
            @PathVariable Long tankId,
            @PathVariable Long scheduleId,
            @RequestHeader("X-User-Id") Long userId,
            @Valid @RequestBody FeedingScheduleUpdateRequest request) {
        return ApiResponse.ok(feedingScheduleService.update(tankId, scheduleId, userId, request));
    }

    @DeleteMapping("/{scheduleId}")
    public ApiResponse<Void> delete(@PathVariable Long tankId,
                                    @PathVariable Long scheduleId,
                                    @RequestHeader("X-User-Id") Long userId) {
        feedingScheduleService.delete(tankId, scheduleId, userId);
        return ApiResponse.ok();
    }
}
