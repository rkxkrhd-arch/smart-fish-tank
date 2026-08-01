package com.smartfishtank.onboarding;

import com.smartfishtank.common.response.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * 앱 스플래시 진입점.
 *
 * <pre>
 * 앱 실행 → 저장된 userId 가 있나
 *            없음 →              온보딩 → POST /users → userId 저장 → 홈
 *            있음 → GET /users/{id} → 200 홈 / 404 지우고 온보딩
 * </pre>
 *
 * <p><b>{@code POST /users} 는 신원 없이 부르는 유일한 API 다.</b>
 * 서버가 번호를 새로 만들어 돌려주므로 앱이 보낼 식별자가 없다.
 *
 * <p>두 경로 모두 {@code SecurityConfig.PUBLIC_PATHS} 에 등록되어야 한다.
 * 등록하지 않으면 {@code anyRequest().authenticated()} 에 걸려
 * <b>컨트롤러가 아예 호출되지 않는다</b> — 로그도 남지 않는다.
 */
@RestController
@RequestMapping("/api/v1/users")
@RequiredArgsConstructor
public class OnboardingController {

    private final OnboardingService onboardingService;

    /** 온보딩 저장 → 사용자·어항·구성원·어종을 한 번에 만든다. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<UserSessionResponse> create(@RequestBody @Valid OnboardingCreateRequest request) {
        return ApiResponse.ok(onboardingService.create(request));
    }

    /**
     * 저장된 번호가 아직 살아 있는지 확인한다.
     *
     * <p>숫자가 아닌 값({@code /users/abc})은 404 가 아니라 <b>400</b> 이 나간다.
     * {@code MethodArgumentTypeMismatchException} 을 {@code GlobalExceptionHandler} 가
     * 입력값 오류로 처리하기 때문이다. 앱은 <b>404 또는 400 이면 지우고 온보딩</b> 으로 두는 편이 안전하다.
     */
    @GetMapping("/{userId}")
    public ApiResponse<UserSessionResponse> find(@PathVariable Long userId) {
        return ApiResponse.ok(onboardingService.find(userId));
    }
}
