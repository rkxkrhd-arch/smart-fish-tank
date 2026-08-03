package com.smartfishtank.ai.prompt;

import com.smartfishtank.graph.dto.GraphMetric;

/**
 * 표본이 하나도 없을 때 화면에 내보낼 고정 문구. <b>순수 함수다.</b>
 *
 * <h2>🔴 판단 기준은 {@code sampleCount == 0} 이지 지표 이름이 아니다 (2026-08-03 관제탑 지시)</h2>
 *
 * 지금 {@code vision_result} 가 0행이라 활동량만 이 경로를 탄다. 그렇다고
 * {@code if (metric == ACTIVITY)} 로 쓰면 두 가지가 동시에 망가진다.
 *
 * <ul>
 *   <li>카메라가 붙어 데이터가 들어와도 <b>영원히 고정 문구</b>가 나간다.
 *       코드를 고치기 전까지 아무도 눈치채지 못한다 — 화면에 글이 멀쩡히 있기 때문이다</li>
 *   <li>반대로 Pico 가 죽어 수온이 0행이 되면 <b>빈 입력으로 모델을 부른다.</b>
 *       "데이터가 없다" 를 24시간 요약으로 설명하라는 것이라, 모델은 그럴듯한 거짓을 만든다</li>
 * </ul>
 *
 * 그래서 <b>부를지 말지</b>는 표본 수가 정하고, 이 클래스는 <b>어떤 문장을 쓸지</b>만 고른다.
 * 지표는 문구를 고르는 데만 쓰인다.
 *
 * <h2>왜 지표마다 문장이 다른가</h2>
 *
 * 원인이 다르고, 사용자가 할 수 있는 일이 다르다. 활동량이 없는 것은 <b>카메라 모듈</b>이
 * 아직 없어서고, 수온이 없는 것은 <b>센서 기기</b>가 조용해서다. 한 문장으로 뭉치면
 * 어느 쪽이든 "무엇을 확인해야 하는지" 를 말해주지 못한다.
 */
public final class NoDataMessages {

    private NoDataMessages() {
    }

    /**
     * @return 이 지표에 표본이 없을 때 {@code AiSummaryCard} 에 그대로 들어갈 문장.
     *         <b>빈 문자열을 돌려주지 않는다</b> — 빈 카드는 실패가 성공처럼 보이는 화면이다
     */
    public static String of(GraphMetric metric) {
        return switch (metric) {
            case ACTIVITY -> "활동량 데이터가 아직 수집되지 않았습니다. 카메라 모듈이 연결되면 표시됩니다.";
            case AMMONIA -> "암모니아 측정값이 아직 없습니다. 센서가 연결되면 최근 24시간 요약을 보여드립니다.";
            case PH -> "pH 측정값이 아직 없습니다. 센서가 연결되면 최근 24시간 요약을 보여드립니다.";
            case TEMPERATURE -> "수온 측정값이 아직 없습니다. 센서가 연결되면 최근 24시간 요약을 보여드립니다.";
        };
    }
}
