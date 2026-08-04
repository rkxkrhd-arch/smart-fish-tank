package com.smartfishtank.cohabitation;

/**
 * 한국어 조사 선택 — 앞말의 받침 유무로 은/는, 이/가 를 고른다.
 *
 * <p>합사 판정 문구는 앱 화면에 그대로 나간다. "블루탱 는 주의가 필요합니다" 처럼
 * 어색하면 사용자가 기계가 쓴 글로 읽는다. 어종 이름이 데이터에서 오기 때문에
 * 문장을 미리 써둘 수 없어 조사를 계산해야 한다.
 *
 * <p>한글 음절은 유니코드에서 <code>(초성 × 21 + 중성) × 28 + 종성</code> 으로 배치돼 있다.
 * 그래서 <code>(코드 - 0xAC00) % 28</code> 이 0 이 아니면 받침이 있다.
 */
final class Josa {

    private static final char HANGUL_FIRST = 0xAC00;   // '가'
    private static final char HANGUL_LAST = 0xD7A3;    // '힣'
    private static final int FINAL_CONSONANT_COUNT = 28;

    private Josa() {
    }

    /** 은 / 는 */
    static String eunNeun(String word) {
        return hasFinalConsonant(word) ? "은" : "는";
    }

    /** 이 / 가 */
    static String iGa(String word) {
        return hasFinalConsonant(word) ? "이" : "가";
    }

    /**
     * 와 / 과 — 은/는 과 <b>붙는 방향이 반대</b>다.
     *
     * <pre>
     * 받침 있음   블루탱  →  블루탱은 · 블루탱과
     * 받침 없음   곰치    →  곰치는  · 곰치와
     * </pre>
     *
     * 두 어종을 나란히 부르는 문구("A 와 B 둘 다 영역성이 있어")에 쓴다.
     * 하드코딩하면 "배슬렛 와 흰동가리" 가 나온다 — 실제로 그렇게 냈다가 고쳤다.
     */
    static String waGwa(String word) {
        return hasFinalConsonant(word) ? "과" : "와";
    }

    /**
     * 마지막 <b>한글 음절</b>의 받침 유무.
     *
     * <p>어종 이름이 "모레이 (곰치)" 처럼 괄호로 끝나거나
     * "Genicanthus 속 엔젤피시" 처럼 라틴 문자가 섞여 있어서,
     * 맨 끝 글자가 아니라 <b>뒤에서부터 처음 만나는 한글 음절</b>을 본다.
     *
     * <p>한글이 하나도 없으면 받침 없는 것으로 본다 — 조사를 붙일 근거가 없을 때
     * "는/가" 쪽이 덜 어색하다.
     */
    static boolean hasFinalConsonant(String word) {
        if (word == null) {
            return false;
        }
        for (int i = word.length() - 1; i >= 0; i--) {
            char c = word.charAt(i);
            if (c >= HANGUL_FIRST && c <= HANGUL_LAST) {
                return (c - HANGUL_FIRST) % FINAL_CONSONANT_COUNT != 0;
            }
        }
        return false;
    }
}
