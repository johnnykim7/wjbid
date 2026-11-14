package com.biddingagency.domain.samkey;

/**
 * SAM 키를 밖에 낼 때의 꼴 (BIZ-142).
 */
public final class SamKeys {

    /** "SAM-" 과 뒤 8자 */
    static final int VISIBLE_CHARS = 12;
    /** 키가 짧아 앞 12자가 키의 대부분이면 앞 4자 이하만 보인다 */
    static final int SHORT_VISIBLE_CHARS = 4;
    private static final String ELLIPSIS = "…";

    private SamKeys() {
    }

    public static String mask(String key) {
        if (key == null || key.isEmpty()) {
            return null;
        }
        int visible = key.length() > VISIBLE_CHARS * 2 ? VISIBLE_CHARS : Math.min(SHORT_VISIBLE_CHARS, key.length() / 2);
        return key.substring(0, visible) + ELLIPSIS;
    }
}
