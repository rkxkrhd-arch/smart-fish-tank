package com.smartfishtank.alert.dto;

import java.util.List;

/**
 * {@code GET /api/v1/tanks/{tankId}/alerts} 응답.
 *
 * <h2>필드 이름은 FE 요청서 예시를 따랐다 (2026-08-02)</h2>
 *
 * <pre>
 * data.content         알림 배열     Spring {@code Page} 와 같은 이름이다
 * data.page            0-based 쪽번호
 * data.size            적용된 크기
 * data.totalElements   전체 개수
 * </pre>
 *
 * <p>⚠️ <b>Spring {@code Page} 표준과 한 군데 다르다.</b> Spring 은 쪽번호를 {@code number} 라 부르고
 * FE 예시는 {@code page} 라 적었다. <b>{@code page} 를 택했다</b> — FE 가 직접 쓴 이름이고,
 * {@code number} 는 무엇의 번호인지 이름만으로 알 수 없다.
 *
 * <p>{@code Page<T>} 객체를 그대로 직렬화하지 않는 이유는 따로 있다. 그 JSON 은
 * {@code pageable}·{@code sort}·{@code first}·{@code last}·{@code empty}·{@code numberOfElements} 를
 * 함께 쏟아내는데 FE 가 하나도 안 쓰고, 구조가 버전에 따라 바뀐다(Spring 이 직렬화 경고를 낸다).
 * 계약으로 삼기에 불안정하다.
 *
 * @param page  <b>0-based 다.</b> 요청값을 그대로 되돌려 싣는다 — FE 가 1 을 보내
 *              두 번째 페이지를 받고도 모르는 상황을 막는 유일한 방법이다
 * @param size  실제로 적용된 크기. 요청이 상한을 넘으면 잘린 값이 여기 담긴다
 * @param hasNext {@code totalPages} 로 계산할 수 있지만 함께 준다.
 *                무한 스크롤에서 FE 가 매번 같은 계산을 다시 하게 두지 않는다
 */
public record AlertListResponse(
        List<AlertItem> content,
        int page,
        int size,
        long totalElements,
        int totalPages,
        boolean hasNext
) {

    public static AlertListResponse of(List<AlertItem> content, int page, int size, long totalElements) {
        int totalPages = size == 0 ? 0 : (int) Math.ceil((double) totalElements / size);
        return new AlertListResponse(content, page, size, totalElements, totalPages, page + 1 < totalPages);
    }
}
