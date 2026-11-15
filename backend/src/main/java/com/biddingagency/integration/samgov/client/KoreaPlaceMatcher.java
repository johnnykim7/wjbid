package com.biddingagency.integration.samgov.client;

import com.biddingagency.domain.base.service.BaseMatcher;

import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * SAM 수행 장소가 한국인지 본다 (BIZ-149, CR-205).
 *
 * <p>나라 코드가 있으면 그것으로만 정한다. 미국 공고의 주소에도 Korea 가 드는 일이 있다.
 * 나라 코드가 없으면 거리 주소와 도시 이름에서 한국 지명(POL-045)을 낱말 단위로 찾는다.
 * 411TH CSB 공고는 나라 코드 없이 "Osan Air Base" 같은 주소 글만 오는 일이 많다.
 * 기지 목록의 찾을 낱말은 쓰지 않는다. WALKER, HENRY 같은 흔한 이름이 주소만 적은 미국 공고에 걸린다.
 */
public final class KoreaPlaceMatcher {

    /** SAM 이 쓰는 ISO 3166 세 글자 나라 코드 */
    static final String KOREA_COUNTRY_CODE = "KOR";

    private final List<Pattern> placePatterns;

    private KoreaPlaceMatcher(List<Pattern> placePatterns) {
        this.placePatterns = placePatterns;
    }

    public static KoreaPlaceMatcher of(List<String> koreaPlaceTerms) {
        return new KoreaPlaceMatcher(koreaPlaceTerms.stream().map(BaseMatcher::wordPattern).toList());
    }

    public boolean matches(Map<String, Object> placeOfPerformance) {
        if (placeOfPerformance == null) return false;
        String countryCode = code(placeOfPerformance.get("country"));
        if (countryCode != null) {
            return KOREA_COUNTRY_CODE.equalsIgnoreCase(countryCode);
        }
        return Stream.of(placeOfPerformance.get("streetAddress"), placeOfPerformance.get("streetAddress2"),
                        name(placeOfPerformance.get("city")))
                .filter(String.class::isInstance)
                .map(String.class::cast)
                .anyMatch(text -> placePatterns.stream().anyMatch(p -> p.matcher(text).find()));
    }

    private static String code(Object node) {
        if (node instanceof Map<?, ?> m && m.get("code") instanceof String s && !s.isBlank()) return s.trim();
        return null;
    }

    private static Object name(Object node) {
        return node instanceof Map<?, ?> m ? m.get("name") : null;
    }
}
